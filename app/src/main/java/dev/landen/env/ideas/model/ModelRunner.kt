package dev.landen.env.ideas.model

import android.content.Context
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.IdeaInput
import dev.landen.env.ideas.IdeaSettings
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.RuleExtractor
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Reads ideas that are still on the rules' guess with the model, up to 20 at a time and 80 a day.
 * The message text comes back from the Feed (which keeps it 30 days anyway); Review never stores it.
 */
class ModelRunner(
    private val context: Context,
    private val db: suspend () -> EnvDatabase,
    private val ideas: IdeasRepository,
    private val store: ModelStore,
    private val client: ModelClient,
    private val settings: () -> IdeaSettings,
) {
    private val mutex = Mutex()
    private val zone = ZoneId.of(CalendarRules.ZONE)

    /** Something new arrived: wake the batch (no-op without a model). */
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
        if (room <= 0) return 0
        val pending = db().ideas().pendingForModel(room)
        if (pending.isEmpty()) return 0
        val inputs = pending.mapNotNull { idea -> inputFor(idea)?.let { idea to it } }
        if (inputs.isEmpty()) return 0
        val batch = client.run(inputs.map { (_, input) -> ModelPrompt.full(input, zone) })
        if (batch == null) {
            store.record(0, 0, "the model didn't start")
            return 0
        }
        val s = settings()
        var readable = 0
        inputs.forEachIndexed { i, (idea, input) ->
            val fallback = RuleExtractor.extract(input, s.rules)
            val ext = ModelPrompt.parse(batch.outputs.getOrNull(i), input, fallback)
            if (ext != null) readable++
            ideas.refine(idea.id, input, ext)
        }
        // Say so in Setup when the model ran but none of its answers were in the app's format
        // (a model file this LiteRT-LM can't fully read answers with chit-chat): the rules' guesses stand.
        val error = batch.error ?: if (readable == 0 && batch.outputs.isNotEmpty()) "the model answered, but not in the app's format, so the rules' guesses stand" else null
        store.record(inputs.size, batch.ms, error)
        inputs.size
    }

    /** Rebuilds the message from the Feed row. Quiet apps stay unread by the model too. */
    private suspend fun inputFor(idea: CalendarIdeaEntity): IdeaInput? {
        val id = idea.feedItemId ?: return null
        val feed = db().feed()
        val item = feed.get(id) ?: return null
        val messages = feed.recentMessages(id, 3).filter { !it.isSelf }
        val text = if (item.isConversation) messages.lastOrNull()?.text ?: item.preview
        else messages.firstOrNull()?.text ?: item.preview
        return IdeaInput(
            packageName = item.packageName,
            appLabel = item.appLabel,
            section = Section.parse(item.section) ?: Section.Updates,
            sender = idea.sender,
            title = if (item.isConversation) item.title else item.title,
            text = text,
            postTime = idea.createdAt,
            isConversation = item.isConversation,
            isGroup = item.isGroup,
            threadKey = item.threadKey,
            feedItemId = id,
        )
    }
}
