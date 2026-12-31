package dev.landen.env.ideas.model

import android.content.Context
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.ideas.IdeaInput
import dev.landen.env.ideas.IdeaSettings
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.ReviewText
import dev.landen.env.ideas.RuleExtractor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The on-phone AI's look at new cards before you see them: is this worth asking about, going by the
 * chat and what you explained? It also fills in a name or a place the rules couldn't find. Up to 20
 * questions at a time and 80 a day; past that, or without a model, cards show as the rules made them.
 * The message text comes back from the Feed (which keeps it 30 days anyway); Review never stores it.
 */
class ModelRunner(
    private val context: Context,
    private val db: suspend () -> EnvDatabase,
    private val ideas: IdeasRepository,
    private val store: ModelStore,
    private val client: ModelClient,
    private val settings: () -> IdeaSettings,
    /** Your words from holding cards that fit this card's place, newest first. */
    private val notes: (IdeaInput) -> List<String> = { emptyList() },
) {
    private val mutex = Mutex()

    /** Something new arrived: wake the batch (no-op without a model). A to-do without a day counts as soon. */
    fun wake(idea: CalendarIdeaEntity) {
        if (!store.isReady) return
        val soon = idea.startAt == null || idea.startAt - System.currentTimeMillis() < 36 * 3_600_000L
        runCatching { ModelQueue.schedule(context, soon) }
    }

    /** Home opened with ideas waiting: run them while you look, the phone is awake anyway. */
    fun wakeIfWaiting() {
        if (!store.isReady) return
        runCatching { ModelQueue.schedule(context, soon = true) }
    }

    suspend fun runPending(): Int = mutex.withLock {
        val used = store.usage().runsToday
        val room = (ModelStore.DAILY_CAP - used).coerceAtMost(ModelStore.BATCH)
        if (room <= 0) {
            ideas.showUnchecked()
            return 0
        }
        val pending = db().ideas().pendingForModel(room)
        val found = pending.mapNotNull { idea -> ideas.message(idea)?.let { idea to it } }
        // The message is gone, so there's nothing to look at.
        (pending - found.map { it.first }.toSet()).forEach { ideas.pass(it.id) }
        // One question a card, and one more when you wrote something the app itself can't follow. What doesn't fit waits for the next round.
        var left = room
        val inputs = found.takeWhile { (_, input) -> left -= if (notes(input).isEmpty()) 1 else 2; left >= 0 }
        if (inputs.isEmpty()) return 0
        val rules = settings().rules
        // And one for plans the rules couldn't name or place.
        val gaps = inputs.map { (idea, input) -> idea.kind == IdeasRepository.KIND_EVENT && (idea.location == null || idea.title.startsWith("Plans") || idea.title == "Meet up") && !input.isSelf }
        val prompts = ArrayList<String>()
        val systems = ArrayList<String>()
        inputs.forEach { (idea, input) ->
            prompts += ModelPrompt.check(input, idea.title, idea.kind == IdeasRepository.KIND_TASK, ReviewText.whenText(idea.startAt, idea.hasTime, input.postTime))
            systems += ModelPrompt.CHECK
        }
        val ruled = HashMap<Int, Int>()
        inputs.forEachIndexed { i, (idea, input) ->
            val n = notes(input).ifEmpty { return@forEachIndexed }
            ruled[i] = prompts.size
            prompts += ModelPrompt.rules(input, ReviewText.whenText(idea.startAt, idea.hasTime, input.postTime), n)
            systems += ModelPrompt.RULES
        }
        val second = HashMap<Int, Int>()
        inputs.forEachIndexed { i, (_, input) ->
            if (gaps[i] && prompts.size < room) { second[i] = prompts.size; prompts += ModelPrompt.full(input); systems += ModelPrompt.SYSTEM }
        }
        val batch = client.run(prompts, systems)
        if (batch == null || batch.outputs.isEmpty()) {
            store.record(0, batch?.ms ?: 0, batch?.error ?: "the model didn't start")
            ideas.showUnchecked()
            return 0
        }
        var readable = 0
        inputs.forEachIndexed { i, (idea, input) ->
            val fallback = RuleExtractor.extract(input, rules)
            val ext = second[i]?.let { ModelPrompt.parse(batch.outputs.getOrNull(it), input, fallback) }
            val answer = ModelPrompt.answer(batch.outputs.getOrNull(i))
            if (answer != null) readable++
            val hidden = ruled[i]?.let { ModelPrompt.hides(batch.outputs.getOrNull(it)) } == true
            ideas.refine(idea.id, input, ext, keep = answer != false && !hidden, why = if (hidden) "The AI thinks you don't want this, from what you wrote" else null)
        }
        // Say so in Settings when the model ran but none of its answers were in the app's format
        // (a model file this LiteRT-LM can't fully read answers with chit-chat): the rules' guesses stand.
        val error = batch.error ?: if (readable == 0) "the model answered, but not in the app's format, so the rules' guesses stand" else null
        store.record(prompts.size, batch.ms, error)
        inputs.size
    }
}
