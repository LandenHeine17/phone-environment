package dev.landen.env.ideas

import android.util.Log
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.notifications.model.PhoneItself
import dev.landen.env.notifications.model.Stores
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
    /** Quiet apps: a to-do would show their words, so they only get plans. */
    val quietApps: Set<String> = emptySet(),
    /** Safe mode: nothing new is suggested. */
    val paused: Boolean = false,
    /** An on-phone AI is there to look at a card before you do. */
    val aiFirst: Boolean = false,
)

/**
 * Review: every suggestion from a message, a to-do or a plan, waits here for one answer. Runs after the
 * Feed saved a message (never allowed to break that), on the same one-at-a-time queue.
 */
class IdeasRepository(
    private val db: suspend () -> EnvDatabase,
    private val writer: CalendarAccess,
    private val todos: TodoRepository,
    private val settings: () -> IdeaSettings,
    /** A source's trust from your Review answers (and official senders). */
    private val trusted: (IdeaInput) -> Boolean = { false },
    /** Wakes the on-phone model for new ideas (no-op until a model is imported). */
    private val onNewIdea: (CalendarIdeaEntity) -> Unit = {},
    /** The message an idea came from (from the Feed, already redacted), for "Include the message line". */
    private val messageText: suspend (CalendarIdeaEntity) -> String? = { null },
    /** What your answers and your own words taught. */
    private val book: TasteBook? = null,
    /** A card just became visible in Review. */
    private val onShown: (CalendarIdeaEntity) -> Unit = {},
) {
    private val mutex = Mutex()

    fun observeReview(): Flow<List<CalendarIdeaEntity>> = flow { emitAll(db().ideas().observeReview()) }
    fun observeReviewCount(): Flow<Int> = flow { emitAll(db().ideas().observeReviewCount()) }
    fun observeCheckingCount(): Flow<Int> = flow { emitAll(db().ideas().observeCheckingCount()) }
    fun observeSkipped(): Flow<List<CalendarIdeaEntity>> = flow { emitAll(db().ideas().observeSkipped(System.currentTimeMillis() - 7 * DAY)) }

    /**
     * One message. Returns the idea that was saved (in Review, added, skipped), or null when there
     * was nothing in it for you. [extraction] lets the model's answer replace the rules' guess.
     */
    suspend fun consider(input: IdeaInput, extraction: Extraction? = null, now: Long = System.currentTimeMillis()): CalendarIdeaEntity? = mutex.withLock {
        val s = settings()
        if ((!s.on || s.paused) && !input.fromShare) return null
        val verdict = Prefilter.check(input, s.skipApps, s.skipChats, s.lockParty)
        if (verdict == Prefilter.Verdict.Off) return null
        // First what it does to a card that's already waiting: "can't, sorry" and "it's cancelled" settle it.
        if (input.isConversation && !input.fromShare && input.packageName != s.lockParty && settle(input, now)) return null
        if (verdict != Prefilter.Verdict.Keep) return null
        val ext = extraction ?: RuleExtractor.extract(input, s.rules)
        if (ext.kind == IdeaKind.Task && !input.fromShare) {
            if (input.packageName in s.quietApps) return null
            if (todos.wasMuted(input.packageName, Prefilter.combined(input))) return null
        }
        val c = build(input, ext, s, now) ?: return null
        val dao = db().ideas()
        if (dao.byDedupeKey(c.dedupeKey) != null) return null
        // The next message about the same thing ("actually 8", "at Lazlo's") changes the card instead of adding one.
        if (input.isConversation && c.status == IdeaStatus.REVIEW) {
            val same = dao.waitingFrom(input.sourceKey, now - 2 * RuleExtractor.TALK).firstOrNull { it.kind == c.kind && it.sort != null && it.topic == c.topic && !it.fromShare && (ext.changes || goesWith(it, c)) }
            if (same != null) {
                val timed = c.startAt != null && (c.hasTime || same.startAt == null || !same.hasTime)
                dao.update(
                    same.copy(
                        startAt = if (timed) c.startAt else same.startAt,
                        endAt = if (timed) c.endAt else same.endAt,
                        hasTime = if (timed) c.hasTime else same.hasTime,
                        datePhrase = if (timed) c.datePhrase else same.datePhrase,
                        location = c.location ?: same.location,
                        bring = c.bring ?: same.bring,
                        reason = if (timed) c.reason else same.reason,
                        messageAt = c.messageAt,
                    ),
                )
                return null
            }
        }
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
        // With an AI on the phone, it looks before you do (what you shared yourself doesn't wait).
        val first = if (c.status == IdeaStatus.REVIEW && s.aiFirst && !c.fromShare && c.feedItemId != null) c.copy(status = IdeaStatus.CHECKING) else c
        var saved = first.copy(id = dao.insert(first))
        if (saved.id <= 0) return null
        if (saved.autoAdded) {
            val done = carryOut(saved)
            // If the write didn't work (calendar not synced, permission off), it waits in Review instead.
            saved = done ?: saved.copy(status = IdeaStatus.REVIEW, reason = lastError ?: "Couldn't add it on its own", autoAdded = false, decidedAt = null)
            dao.update(saved)
        }
        if (saved.status == IdeaStatus.REVIEW) runCatching { onShown(saved) }
        if ((saved.status == IdeaStatus.REVIEW || saved.status == IdeaStatus.CHECKING) && !saved.byModel) runCatching { onNewIdea(saved) }
        saved
    }

    /** Same plan, more detail: one of them has no time yet, or they're within the same day. */
    private fun goesWith(old: CalendarIdeaEntity, new: CalendarIdeaEntity): Boolean {
        if (old.kind == KIND_TASK) return old.startAt == null && Dedupe.keyWords(old.title).intersect(Dedupe.keyWords(new.title)).isNotEmpty()
        if (old.startAt == null || new.startAt == null) return true
        return IdeaTime.day(old.startAt, old.hasTime) == IdeaTime.day(new.startAt, new.hasTime)
    }

    /** Does this message answer or call off the newest card from this chat? True = it did, and there's nothing more in it. */
    private suspend fun settle(input: IdeaInput, now: Long): Boolean {
        val dao = db().ideas()
        val card = dao.waitingFrom(input.sourceKey, now - 12 * HOUR).firstOrNull { it.sort != null && !it.fromShare } ?: return false
        val close = RuleExtractor.closes(input.text, input.isSelf, input.isGroup, Sort.parse(card.sort))
        if (close != null) {
            dao.update(card.copy(status = IdeaStatus.SKIPPED, reason = close.why, decidedAt = now))
            return input.isSelf || close != RuleExtractor.Close.Off || RuleExtractor.extract(input, settings().rules).kind == IdeaKind.None
        }
        if (input.isSelf && card.kind == KIND_EVENT && card.going != "yes" && RuleExtractor.agrees(input.text)) dao.update(card.copy(going = "yes"))
        return input.isSelf
    }

    /**
     * The model looked at a waiting card. [keep] = false puts it under Skipped instead; otherwise it shows
     * in Review, with whatever [ext] could add (a name, a place). Null [ext] = the rules' reading stays.
     */
    suspend fun refine(id: Long, input: IdeaInput, ext: Extraction?, now: Long = System.currentTimeMillis(), keep: Boolean = true) {
        var shown: CalendarIdeaEntity? = null
        mutex.withLock {
            val dao = db().ideas()
            val old = dao.get(id) ?: return@withLock
            if (old.status != IdeaStatus.REVIEW && old.status != IdeaStatus.CHECKING) return@withLock
            if (!keep) {
                dao.update(old.copy(status = IdeaStatus.SKIPPED, reason = "The AI didn't think it's for you", byModel = true, decidedAt = now))
                return@withLock
            }
            val seen = old.copy(status = IdeaStatus.REVIEW, byModel = true)
            val fresh = ext?.takeIf { it.kind != IdeaKind.None }?.let { build(input.copy(fromShare = old.fromShare), it, settings(), now) }
            var next = if (fresh == null || (fresh.status != IdeaStatus.REVIEW && !fresh.autoAdded)) seen
            else fresh.copy(id = old.id, createdAt = old.createdAt, dedupeKey = old.dedupeKey, feedItemId = old.feedItemId, byModel = true)
            if (next.autoAdded) {
                next = carryOut(next) ?: next.copy(status = IdeaStatus.REVIEW, reason = lastError ?: "Couldn't add it on its own", autoAdded = false, decidedAt = null)
            }
            dao.update(next)
            if (old.status == IdeaStatus.CHECKING && next.status == IdeaStatus.REVIEW) shown = next
        }
        shown?.let { runCatching { onShown(it) } }
    }

    /** The message is gone, so the AI can't look: the card shows as it is. */
    suspend fun pass(id: Long) {
        val shown = mutex.withLock {
            val old = db().ideas().get(id)?.takeIf { it.status == IdeaStatus.REVIEW || it.status == IdeaStatus.CHECKING } ?: return
            db().ideas().update(old.copy(status = IdeaStatus.REVIEW, byModel = true))
            old
        }
        if (shown.status == IdeaStatus.CHECKING) runCatching { onShown(shown.copy(status = IdeaStatus.REVIEW)) }
    }

    /** The message a card came from with the chat before it, read back from the Feed. Null when it's gone. */
    suspend fun message(idea: CalendarIdeaEntity): IdeaInput? {
        val id = idea.feedItemId ?: return null
        val feed = db().feed()
        val item = feed.get(id) ?: return null
        val lines = feed.recentMessages(id, 60).reversed()
        val at = idea.messageAt
        // Cards from before December 31 don't say which message; it's the last one that was there by then.
        val i = if (at != null) lines.indexOfLast { !it.isSelf && it.time == at } else lines.indexOfLast { !it.isSelf && it.time <= idea.createdAt }
        if (item.isConversation && i < 0) return null
        val m = lines.getOrNull(i)
        // A long email is only kept in part, and part of it isn't enough to judge it by.
        if (!item.isConversation && (m?.text ?: item.preview).length >= 590) return null
        return IdeaInput(
            packageName = item.packageName,
            appLabel = item.appLabel,
            section = dev.landen.env.notifications.model.Section.parse(item.section) ?: dev.landen.env.notifications.model.Section.Updates,
            sender = idea.sender ?: m?.sender,
            title = item.title,
            text = m?.text ?: item.preview,
            postTime = at ?: m?.time ?: idea.createdAt,
            isConversation = item.isConversation,
            isGroup = item.isGroup,
            threadKey = item.threadKey,
            feedItemId = id,
            before = if (item.isConversation) lines.take(i).takeLast(8).map { ChatLine(it.sender, it.text, it.time, it.isSelf) } else emptyList(),
        )
    }

    /** The AI couldn't look (no battery, no memory, taking too long): show them as they are. */
    suspend fun showUnchecked(olderThan: Long = 0L, now: Long = System.currentTimeMillis()) = mutex.withLock {
        val dao = db().ideas()
        val waiting = dao.waiting().filter { it.status == IdeaStatus.CHECKING && it.createdAt <= now - olderThan }
        if (waiting.isNotEmpty() && dao.showUnchecked(now - olderThan + 1) > 0) waiting.forEach { runCatching { onShown(it.copy(status = IdeaStatus.REVIEW)) } }
    }

    /**
     * Once, after the update that made one Review: cards the old reading left there are read again the new
     * way. What it wouldn't have asked about goes to Skipped, where you can still get it back for a week.
     * [find] gets the message (with the chat before it), or null when it's gone; then the card stays.
     */
    suspend fun readAgain(now: Long = System.currentTimeMillis(), find: suspend (CalendarIdeaEntity) -> IdeaInput? = ::message): Int = mutex.withLock {
        val dao = db().ideas()
        var moved = 0
        // Cards from notifications that aren't read anymore: the phone's own, and ads from shops.
        for (card in dao.waiting()) {
            if (card.fromShare || card.reason == ASKED || card.reason == UNDONE) continue
            val phone = PhoneItself.isIt(card.sourcePackage)
            if (!phone && !Stores.isStore(card.sourceLabel, card.sourcePackage)) continue
            val said = if (phone) "" else runCatching { find(card) }.getOrNull()?.let { Prefilter.combined(it) } ?: card.title
            if (phone || Stores.isAd(card.sourceLabel, card.sourcePackage, said)) {
                dao.update(card.copy(status = IdeaStatus.SKIPPED, reason = if (phone) "From the phone itself, not from a person" else "Looks like an ad", decidedAt = now))
                moved++
            }
        }
        val all = dao.oldReadings()
        for (old in all) {
            val input = if (old.fromShare) null else runCatching { find(old) }.getOrNull()
            val ext = input?.let { RuleExtractor.extract(it, settings().rules) }
            val asked = old.reason == ASKED || old.reason == UNDONE
            val place = input?.placeKey ?: old.sourceKey
            // A to-do and a plan from the same message: one card is enough.
            val better = if (ext?.kind == IdeaKind.Task) KIND_TASK else KIND_EVENT
            val twin = ext != null && !asked && old.kind != better && old.feedItemId != null &&
                all.any { it.feedItemId == old.feedItemId && it.kind == better && kotlin.math.abs(it.createdAt - old.createdAt) < 60_000L }
            if (ext != null && !asked && (ext.kind == IdeaKind.None || twin)) {
                dao.update(old.copy(status = IdeaStatus.SKIPPED, reason = if (twin) "It was here twice" else "Not something for you, read again", sort = ext.sort.name, topic = ext.topic, place = place, decidedAt = now))
                moved++
            } else {
                val sort = ext?.sort ?: if (old.kind == KIND_TASK) Sort.Ask else Sort.Notice
                val reason = old.reason?.takeUnless { it in OLD_REASONS }
                // The old reading named a to-do by quoting the message. A name you typed isn't in the message, so it stays.
                val quoted = ext != null && ext.kind == IdeaKind.Task && old.kind == KIND_TASK && input.text.contains(old.title.removePrefix("${input.sender}: ").removeSuffix("…").trim(), ignoreCase = true)
                dao.update(old.copy(title = if (quoted) ext.what else old.title, sort = sort.name, topic = ext?.topic.orEmpty(), place = place, messageAt = input?.postTime, reason = reason))
            }
        }
        moved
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
        val facts = CardFacts(
            place = input.placeKey, placeName = placeName(input), sender = input.sender, app = input.packageName, appLabel = input.appLabel,
            sort = ext.sort, topic = ext.topic, kind = ext.kind, title = title, text = text, isGroup = input.isGroup, hasDay = resolved != null, hasTime = resolved?.hasTime == true,
            at = localTime(resolved?.start, resolved?.hasTime == true),
        )
        val taught = if (input.fromShare || book == null) Verdict.ASK else Tastes.judge(facts, book.tastes, book.tally)
        var decision = Decide.decide(input, ext, calendar, resolved, dedupe, s.rules, ext.confidence, s.autoAdd, trusted(input), now) ?: return null
        if (taught.quiet && decision.status !in setOf(IdeaStatus.ALREADY, IdeaStatus.SKIPPED) && decision.reason?.startsWith("New place") != true) decision = Decision(IdeaStatus.SKIPPED, taught.why)
        // "Put these on my to-do list" changes what's offered first, never what's added on its own.
        val kind = taught.kind ?: ext.kind
        if (kind != ext.kind && decision.autoAdded) decision = Decision(IdeaStatus.REVIEW, null)
        val dayKey = resolved?.start?.let { if (resolved.hasTime) it / (30 * 60_000L) else IdeaTime.day(it, hasTime = false).toEpochDay() }
        return CalendarIdeaEntity(
            createdAt = now,
            kind = if (kind == IdeaKind.Task) KIND_TASK else KIND_EVENT,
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
            sort = ext.sort.name,
            topic = ext.topic,
            messageAt = input.postTime,
            place = input.placeKey,
        )
    }

    private fun placeName(input: IdeaInput): String = (if (input.isConversation) input.title ?: input.sender else input.sender ?: input.title)?.takeIf { it.isNotBlank() } ?: input.appLabel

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

    /** The To-do button: onto your list, whatever it looked like. */
    suspend fun taskInstead(id: Long): String? = answer(id) { idea ->
        val done = carryOut(idea.copy(kind = KIND_TASK)) ?: return@answer lastError ?: "Couldn't add the to-do."
        db().ideas().update(done)
        null
    }

    /** The Calendar button. Needs a day; Review asks for one first when there isn't. */
    suspend fun planInstead(id: Long): String? = answer(id) { idea ->
        val end = idea.endAt ?: idea.startAt?.takeIf { idea.hasTime }?.plus(HOUR)
        val done = carryOut(idea.copy(kind = KIND_EVENT, endAt = end)) ?: return@answer lastError ?: "Couldn't add it."
        db().ideas().update(done)
        null
    }

    /** No. Counts toward quieting that kind of message from that chat. Returns what to tell you. */
    suspend fun no(id: Long): Pair<String?, String> {
        var said = "Okay, gone"
        val why = answer(id) { idea ->
            db().ideas().update(idea.copy(status = IdeaStatus.NOT_GOING, decidedAt = System.currentTimeMillis()))
            answered(idea, IdeaStatus.NOT_GOING)
            val f = facts(idea, "")
            if (book != null && f != null) {
                book.count(Tastes.key(f.place, f.sort, f.topic), 0, 1, f.placeName)
                said = Tastes.afterNo(f, book.tally)
            }
            null
        }
        return why to said
    }

    /** Undo after a No: the card is back and the No doesn't count. */
    suspend fun undoNo(id: Long): String? = mutex.withLock {
        val idea = db().ideas().get(id) ?: return@withLock "That card is gone."
        if (idea.status != IdeaStatus.NOT_GOING) return@withLock null
        db().ideas().update(idea.copy(status = IdeaStatus.REVIEW, decidedAt = null))
        val f = facts(idea, "")
        if (book != null && f != null) book.count(Tastes.key(f.place, f.sort, f.topic), 0, -1, f.placeName)
        null
    }

    suspend fun alreadyOnIt(id: Long): String? = answer(id) { idea ->
        db().ideas().update(idea.copy(status = IdeaStatus.ALREADY, reason = "You said it's already there", decidedAt = System.currentTimeMillis()))
        null
    }

    private fun localTime(at: Long?, hasTime: Boolean): java.time.LocalDateTime? = at?.let {
        if (hasTime) java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime() else IdeaTime.day(it, hasTime = false).atStartOfDay()
    }

    /** What learning knows about a card. Null for one from before December 31 with nothing to go on. */
    fun facts(idea: CalendarIdeaEntity, text: String): CardFacts? {
        val sort = Sort.parse(idea.sort) ?: return null
        return CardFacts(
            place = idea.place ?: idea.sourceKey, placeName = idea.chatName ?: idea.sender ?: idea.sourceLabel, sender = idea.sender,
            app = idea.sourcePackage, appLabel = idea.sourceLabel, sort = sort, topic = idea.topic.orEmpty(),
            kind = if (idea.kind == KIND_TASK) IdeaKind.Task else IdeaKind.Event, title = idea.title, text = text,
            isGroup = idea.chatName != null && idea.chatName != idea.sender, hasDay = idea.startAt != null, hasTime = idea.hasTime, at = localTime(idea.startAt, idea.hasTime),
        )
    }

    /** The same with the message it came from, for the hold view. Cards from before December 31 get a fair guess. */
    suspend fun factsOf(idea: CalendarIdeaEntity): CardFacts? {
        val sorted = if (idea.sort != null) idea else idea.copy(sort = (if (idea.kind == KIND_TASK) Sort.Ask else Sort.Notice).name)
        return facts(sorted, runCatching { messageText(idea) }.getOrNull().orEmpty())
    }

    /**
     * You explained something. It's kept, and what's already waiting follows it too. Returns how many
     * cards it put away.
     */
    suspend fun teach(taste: Taste, now: Long = System.currentTimeMillis()): Int = mutex.withLock {
        val b = book ?: return@withLock 0
        b.save(taste)
        val dao = db().ideas()
        var gone = 0
        for (idea in dao.waiting()) {
            if (idea.fromShare) continue
            val f = facts(idea, runCatching { messageText(idea) }.getOrNull().orEmpty()) ?: continue
            if (!Tastes.about(taste, f)) continue
            val v = Tastes.judge(f, listOf(taste), emptyMap())
            when {
                v.quiet -> { dao.update(idea.copy(status = IdeaStatus.SKIPPED, reason = v.why, decidedAt = now)); gone++ }
                v.kind == IdeaKind.Task && idea.kind != KIND_TASK -> dao.update(idea.copy(kind = KIND_TASK))
                v.kind == IdeaKind.Event && idea.kind != KIND_EVENT -> dao.update(idea.copy(kind = KIND_EVENT))
            }
        }
        gone
    }

    /** Undo after explaining: forget it and bring back what it put away. */
    suspend fun unteach(taste: Taste) = mutex.withLock {
        book?.forget(taste.id)
        val dao = db().ideas()
        dao.recent(taste.at - 30 * DAY).filter { it.status == IdeaStatus.SKIPPED && it.decidedAt != null && it.decidedAt >= taste.at && it.reason == "You said: “${taste.said}”" }
            .forEach { dao.update(it.copy(status = IdeaStatus.REVIEW, reason = null, decidedAt = null)) }
    }

    /** Changes a waiting card's name or calendar. */
    suspend fun edit(id: Long, change: (CalendarIdeaEntity) -> CalendarIdeaEntity) {
        answer(id) { idea -> db().ideas().update(change(idea)); null }
    }

    /** "Skipped this week" → back to Review. */
    suspend fun backToReview(id: Long): String? = mutex.withLock {
        val idea = db().ideas().get(id) ?: return@withLock "That card is gone."
        if (idea.status == IdeaStatus.SKIPPED) {
            db().ideas().update(idea.copy(status = IdeaStatus.REVIEW, reason = ASKED, decidedAt = null))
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
        dao.update(idea.copy(status = IdeaStatus.REVIEW, reason = UNDONE, eventId = null, autoAdded = false, decidedAt = null))
        answered(idea, IdeaStatus.NOT_GOING)
        null
    }

    /** Hold → "Never read this chat": its waiting cards go under Skipped. [place] is the chat's key, or a sender's for email. */
    suspend fun dropWaitingFrom(place: String) = mutex.withLock { db().ideas().dropWaitingFrom(place, NOT_READ, System.currentTimeMillis()) }

    /** Undo for that. */
    suspend fun bringBackFrom(place: String) = mutex.withLock { db().ideas().bringBackFrom(place, NOT_READ) }

    /** Hook for learning (M14 counts your answers per source). */
    var answered: (CalendarIdeaEntity, String) -> Unit = { _, _ -> }

    private fun saidYes(idea: CalendarIdeaEntity, status: String) {
        answered(idea, status)
        val f = facts(idea, "") ?: return
        if (!idea.fromShare) book?.count(Tastes.key(f.place, f.sort, f.topic), 1, 0, f.placeName)
    }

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
                lastError = "Couldn't add the to-do."
                return null
            }
            val done = idea.copy(status = IdeaStatus.TASK, decidedAt = now)
            if (!idea.autoAdded) saidYes(idea, IdeaStatus.TASK)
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
                if (!idea.autoAdded) saidYes(idea, IdeaStatus.ADDED)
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
     * you turned on "Include the message line" (Settings → Suggestions from messages), and then just one line.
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
        private const val ASKED = "You asked to see it"
        private const val UNDONE = "You undid this one"
        private const val NOT_READ = "You said not to read this chat"
        /** What cards used to say when there was nothing to say. */
        private val OLD_REASONS = setOf("Watch-only for now", "Tasks always wait for you", "You're invited", "No date I could read", "Doesn't look like a plan")
        /** The longest a card waits for the AI before it shows anyway. */
        const val AI_WAIT = 45 * 60_000L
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
