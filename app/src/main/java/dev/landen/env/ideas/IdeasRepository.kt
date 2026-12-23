package dev.landen.env.ideas

import android.util.Log
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the pipeline needs to know from Settings, read fresh for each message. */
data class IdeaSettings(
    val on: Boolean = true,
    val skipApps: Set<String> = emptySet(),
    val skipChats: Set<String> = emptySet(),
    val rules: CalendarRules = CalendarRules.DEFAULT,
    val autoAdd: Boolean = false,
    val includeLine: Boolean = false,
    val lockParty: String? = null,
    /** School terms for repeating plans (weekly until the last day of classes, skipping breaks). */
    val terms: List<Term> = Repeats.DEFAULT_TERMS,
)

/**
 * The calendar pipeline's storage and its Review answers. Runs after the Feed saved a message
 * (never allowed to break that), on the same one-at-a-time queue.
 */
class IdeasRepository(
    private val db: suspend () -> EnvDatabase,
    private val writer: CalendarAccess,
    private val todos: TodoRepository,
    private val settings: () -> IdeaSettings,
    /** M13: a source's trust from your Review answers (and official senders). */
    private val trusted: (IdeaInput) -> Boolean = { false },
    /** M13: wakes the on-phone model for new ideas (no-op until a model is imported). */
    private val onNewIdea: (CalendarIdeaEntity) -> Unit = {},
    /** The message an idea came from (from the Feed, already redacted), for "Include the message line". */
    private val messageText: suspend (CalendarIdeaEntity) -> String? = { null },
) {
    private val mutex = Mutex()

    fun observeReview(): Flow<List<CalendarIdeaEntity>> = flow { emitAll(db().ideas().observeReview()) }
    fun observeReviewCount(): Flow<Int> = flow { emitAll(db().ideas().observeReviewCount()) }
    fun observeSkipped(): Flow<List<CalendarIdeaEntity>> = flow { emitAll(db().ideas().observeSkipped(System.currentTimeMillis() - 7 * DAY)) }

    /**
     * One message. Returns the idea that was saved (in Review, added, skipped), or null when there
     * was nothing in it. [extraction] lets the model's answer replace the rules' guess (M13).
     */
    suspend fun consider(input: IdeaInput, extraction: Extraction? = null, now: Long = System.currentTimeMillis()): CalendarIdeaEntity? = mutex.withLock {
        val s = settings()
        if (!s.on && !input.fromShare) return null
        if (Prefilter.check(input, s.skipApps, s.skipChats, s.lockParty) != Prefilter.Verdict.Keep) return null
        val ext = extraction ?: RuleExtractor.extract(input, s.rules)
        val c = build(input, ext, s, now) ?: return null
        val dao = db().ideas()
        if (dao.byDedupeKey(c.dedupeKey) != null) return null
        // The same plan from two sources (the GroupMe post and the club email): one card, the second only adds detail.
        if (c.startAt != null) {
            val twin = dao.around(c.startAt - 3 * HOUR, c.startAt + 3 * HOUR).firstOrNull { o ->
                Dedupe.sameEvent(c.title, ext.org, c.startAt, c.hasTime, o.asEvent())
            }
            if (twin != null) {
                if (twin.location == null && c.location != null || twin.bring == null && c.bring != null) {
                    dao.update(twin.copy(location = twin.location ?: c.location, bring = twin.bring ?: c.bring))
                }
                return null
            }
        }
        var saved = c.copy(id = dao.insert(c))
        if (saved.id <= 0) return null
        if (saved.autoAdded) {
            val done = carryOut(saved)
            // If the write didn't work (calendar not synced, permission off), it waits in Review instead.
            saved = done ?: saved.copy(status = IdeaStatus.REVIEW, reason = lastError ?: "Couldn't add it on its own", autoAdded = false, decidedAt = null)
            dao.update(saved)
        }
        if (saved.status == IdeaStatus.REVIEW && !saved.byModel) runCatching { onNewIdea(saved) }
        saved
    }

    /**
     * M13: the model read a waiting idea. Its answer replaces the rules' guess (same card, same
     * place in Review); a confident "not a plan" moves it to Skipped. Null = the model gave nothing
     * usable, so the rules' guess stays.
     */
    suspend fun refine(id: Long, input: IdeaInput, ext: Extraction?, now: Long = System.currentTimeMillis()) = mutex.withLock {
        val dao = db().ideas()
        val old = dao.get(id) ?: return@withLock
        if (old.status != IdeaStatus.REVIEW) return@withLock
        if (ext == null) { dao.update(old.copy(byModel = true)); return@withLock }
        if (ext.kind == IdeaKind.None) {
            dao.update(
                if (ext.confidence >= 0.7) old.copy(status = IdeaStatus.SKIPPED, reason = "Doesn't look like a plan", byModel = true, decidedAt = now)
                else old.copy(byModel = true),
            )
            return@withLock
        }
        val fresh = build(input.copy(fromShare = old.fromShare), ext, settings(), now)
        if (fresh == null) { dao.update(old.copy(byModel = true)); return@withLock }
        var next = fresh.copy(id = old.id, createdAt = old.createdAt, dedupeKey = old.dedupeKey, feedItemId = old.feedItemId, byModel = true)
        if (next.autoAdded) {
            next = carryOut(next) ?: next.copy(status = IdeaStatus.REVIEW, reason = lastError ?: "Couldn't add it on its own", autoAdded = false, decidedAt = null)
        }
        dao.update(next)
    }

    /** Builds the candidate: resolve the time, pick the calendar and name, check the calendar, decide. */
    internal fun build(input: IdeaInput, ext: Extraction, s: IdeaSettings, now: Long): CalendarIdeaEntity? {
        if (ext.kind == IdeaKind.None) return null
        val text = Prefilter.combined(input)
        val fromPeople = input.isConversation
        val calendar = s.rules.pickCalendar("$text ${ext.org.orEmpty()} ${ext.what}", fromPeople) ?: CalendarRules.PERSONAL
        val resolved = Resolve.resolve(ext, input.postTime, ext.kind, IdeaTime.zoneFor(input))
        val title = if (ext.kind == IdeaKind.Task) ext.what else s.rules.title(ext.org, ext.what, calendar)
        // A plan with no time looks at its whole day (an all-day event starts the evening before, in UTC).
        val existing = resolved?.let { writer.around(it.start - (if (it.hasTime) 3 else 30) * HOUR, (it.end ?: it.start) + 3 * HOUR) }.orEmpty()
        val dedupe = if (resolved != null && ext.kind == IdeaKind.Event) Dedupe.check(title, ext.org, resolved, ext.where, existing) else Dedupe.Result.New
        val decision = Decide.decide(input, ext, calendar, resolved, dedupe, s.rules, ext.confidence, s.autoAdd, trusted(input), now) ?: return null
        val dayKey = resolved?.start?.let { if (resolved.hasTime) it / (30 * 60_000L) else IdeaTime.day(it, hasTime = false).toEpochDay() }
        return CalendarIdeaEntity(
            createdAt = now,
            kind = if (ext.kind == IdeaKind.Task) KIND_TASK else KIND_EVENT,
            title = title,
            calendar = calendar,
            startAt = resolved?.start,
            endAt = resolved?.end,
            hasTime = resolved?.hasTime == true,
            datePhrase = ext.whenPhrase,
            location = ext.where,
            bring = ext.bring,
            going = ext.going.name.lowercase(),
            repeats = ext.repeats,
            score = ext.confidence,
            status = decision.status,
            reason = decision.reason,
            sourceKey = input.sourceKey,
            sourcePackage = input.packageName,
            sourceLabel = input.appLabel,
            chatName = input.title?.takeIf { input.isConversation },
            sender = input.sender,
            feedItemId = input.feedItemId,
            dedupeKey = "${Dedupe.keyWords(title).sorted().joinToString(" ")}|${dayKey ?: "-"}|${if (dayKey == null) input.sourceKey else ""}",
            eventId = (dedupe as? Dedupe.Result.Same)?.event?.id,
            byModel = ext.byModel,
            fromShare = input.fromShare,
            suspicious = InjectionGuard.isSuspicious(text),
            autoAdded = decision.autoAdded,
            decidedAt = if (decision.status == IdeaStatus.REVIEW) null else now,
        )
    }

    // --- Review answers ---

    // Each answer takes the lock and only counts while the card is still waiting, so a double tap
    // (or the model finishing at the same moment) can't add the same thing twice.

    /** Runs [block] on a card that's still waiting. An answered card is left alone: null, nothing to report. */
    private suspend fun answer(id: Long, block: suspend (CalendarIdeaEntity) -> String?): String? = mutex.withLock {
        val idea = db().ideas().get(id) ?: return@withLock "That card is gone."
        if (idea.status != IdeaStatus.REVIEW) null else block(idea)
    }

    /** Add: writes it to that calendar now (or To-do / Google Tasks for a task). */
    suspend fun add(id: Long): String? = answer(id) { idea ->
        val done = carryOut(idea) ?: return@answer lastError ?: "Couldn't add it."
        db().ideas().update(done)
        null
    }

    /** "Update it": a known event got a new place. */
    suspend fun updateEvent(id: Long): String? = answer(id) { idea ->
        val eventId = idea.eventId ?: return@answer "Couldn't find the event to update."
        val loc = idea.location ?: return@answer "Nothing to update."
        if (!writer.updateLocation(eventId, idea.calendar, loc)) return@answer "Couldn't update it. Phone Env only changes its five calendars."
        db().ideas().update(idea.copy(status = IdeaStatus.ADDED, decidedAt = System.currentTimeMillis()))
        null
    }

    suspend fun taskInstead(id: Long): String? = answer(id) { idea ->
        val done = carryOut(idea.copy(kind = KIND_TASK)) ?: return@answer lastError ?: "Couldn't add the task."
        db().ideas().update(done)
        null
    }

    suspend fun notGoing(id: Long): String? = decide(id, IdeaStatus.NOT_GOING)
    suspend fun alreadyOnIt(id: Long): String? = decide(id, IdeaStatus.ALREADY)

    private suspend fun decide(id: Long, status: String): String? = answer(id) { idea ->
        db().ideas().update(idea.copy(status = status, decidedAt = System.currentTimeMillis()))
        answered(idea, status)
        null
    }

    /** Changes a waiting card's name or calendar. */
    suspend fun edit(id: Long, change: (CalendarIdeaEntity) -> CalendarIdeaEntity) {
        answer(id) { idea -> db().ideas().update(change(idea)); null }
    }

    /** "Skipped this week" → back to Review. */
    suspend fun backToReview(id: Long): String? = mutex.withLock {
        val idea = db().ideas().get(id) ?: return@withLock "That card is gone."
        if (idea.status == IdeaStatus.SKIPPED) {
            db().ideas().update(idea.copy(status = IdeaStatus.REVIEW, reason = "You asked to see it", decidedAt = null))
        }
        null
    }

    /** The newest event added on its own, for Home's "Added … · Undo" line, which goes away after 12 hours. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeLastAutoAdded(clock: () -> Long = System::currentTimeMillis): Flow<CalendarIdeaEntity?> = flow {
        emitAll(
            db().ideas().observeLastAutoAdded().transformLatest { idea ->
                val left = idea?.decidedAt?.let { it + 12 * HOUR - clock() } ?: 0L
                emit(idea.takeIf { left > 0 })
                if (left > 0) {
                    delay(left)
                    emit(null)
                }
            },
        )
    }

    /**
     * M14 Undo: takes an event that was added on its own back off the calendar (only that event, only
     * if it still carries Phone Env's mark) and puts the card back in Review. Counts as a "no" for trust.
     */
    suspend fun undo(id: Long): String? = mutex.withLock {
        val dao = db().ideas()
        val idea = dao.get(id) ?: return@withLock "That card is gone."
        if (!idea.autoAdded || idea.status != IdeaStatus.ADDED) return@withLock "Only things added on their own can be undone here."
        val eventId = idea.eventId ?: return@withLock "Couldn't find the event."
        if (!writer.delete(eventId)) return@withLock "Couldn't remove it. It may have been changed or deleted already."
        dao.update(idea.copy(status = IdeaStatus.REVIEW, reason = "You undid this one", eventId = null, autoAdded = false, decidedAt = null))
        answered(idea, IdeaStatus.NOT_GOING)
        null
    }

    /** Long-press → "Never from this chat": its waiting cards go, and it's never scanned again (Settings can undo). */
    suspend fun dropWaitingFrom(sourceKey: String) = db().ideas().dropWaitingFrom(sourceKey)

    /** Hook for learning (M14 counts your answers per source). */
    var answered: (CalendarIdeaEntity, String) -> Unit = { _, _ -> }

    @Volatile private var lastError: String? = null

    /** Does the write. Returns the updated row, or null with [lastError] set. */
    private suspend fun carryOut(idea: CalendarIdeaEntity): CalendarIdeaEntity? {
        lastError = null
        val now = System.currentTimeMillis()
        if (idea.kind == KIND_TASK) {
            val due = idea.startAt
            runCatching {
                todos.addFromIdea(taskTitle(idea), due, idea.hasTime, idea.datePhrase, idea.sourcePackage, idea.feedItemId)
            }.onFailure { e ->
                Log.w(TAG, "task add failed: ${e.javaClass.simpleName}")
                lastError = "Couldn't add the task."
                return null
            }
            val done = idea.copy(status = IdeaStatus.TASK, decidedAt = now)
            if (!idea.autoAdded) answered(idea, IdeaStatus.TASK)
            return done
        }
        val start = idea.startAt ?: run { lastError = "Pick a date first."; return null }
        // A repeating plan (only ever added from Review) becomes a weekly series for the school term.
        val repeat = if (idea.repeats && idea.hasTime) Repeats.rule(start, settings().terms) else null
        val result = writer.add(
            calendar = idea.calendar,
            title = idea.title,
            start = start,
            end = idea.endAt,
            allDay = !idea.hasTime,
            location = idea.location,
            description = description(idea, repeat, if (settings().includeLine) runCatching { messageText(idea) }.getOrNull() else null),
            repeat = repeat,
        )
        return when (result) {
            is WriteResult.Added -> {
                val done = idea.copy(status = IdeaStatus.ADDED, eventId = result.eventId, decidedAt = now)
                if (!idea.autoAdded) answered(idea, IdeaStatus.ADDED)
                done
            }
            is WriteResult.Failed -> {
                lastError = result.why
                null
            }
        }
    }

    /**
     * "From GroupMe: Lunabotics, Dec 21" and what to bring. The message itself only goes in when
     * you turned on "Include the message line" (Settings → Calendar ideas), and then just one line.
     */
    fun description(idea: CalendarIdeaEntity, repeat: RepeatRule? = null, line: String? = null): String = buildList {
        val day = DateTimeFormatter.ofPattern("MMM d", Locale.US).format(Instant.ofEpochMilli(idea.createdAt).atZone(IdeaTime.phone()))
        val where = listOfNotNull(idea.chatName ?: idea.sender).firstOrNull()
        add(if (idea.fromShare) "Shared to Phone Env, $day" else "From ${idea.sourceLabel}${where?.let { ": $it" } ?: ""}, $day")
        idea.bring?.let { add("Bring: $it") }
        repeat?.let { add("${it.describe()} (${it.termName})") }
        line?.let { MessageLine.of(it) }?.let { add("“$it”") }
        add("Added by Phone Env")
    }.joinToString("\n")

    private fun taskTitle(idea: CalendarIdeaEntity): String =
        if (idea.kind == KIND_TASK || idea.bring == null) idea.title else "Bring ${idea.bring} (${idea.title})"

    /** Passed events leave Review; ideas follow the Feed's 30-day schedule. */
    suspend fun cleanup(now: Long = System.currentTimeMillis()) {
        val dao = db().ideas()
        dao.expirePassed(now)
        dao.deleteOlderThan(now - 30 * DAY)
    }

    suspend fun get(id: Long): CalendarIdeaEntity? = db().ideas().get(id)
    suspend fun clearAll() = db().ideas().deleteAll()
    suspend fun clearSamples() = db().ideas().deleteSamples()

    companion object {
        private const val TAG = "EnvIdeas"
        const val KIND_EVENT = "event"
        const val KIND_TASK = "task"
        const val HOUR = 60 * 60_000L
        const val DAY = 24 * HOUR

        /** A waiting plan as an event, to compare a new one with. All-day events start at midnight UTC, like Android's. */
        private fun CalendarIdeaEntity.asEvent(): ExistingEvent {
            val at = startAt ?: 0
            val begin = if (hasTime) at else IdeaTime.day(at, hasTime = false).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            return ExistingEvent(id, title, begin, endAt ?: 0, !hasTime, calendar, location)
        }
    }
}
