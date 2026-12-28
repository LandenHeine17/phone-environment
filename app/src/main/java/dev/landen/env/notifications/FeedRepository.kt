package dev.landen.env.notifications

import android.util.Log
import dev.landen.env.core.ProblemLog
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.data.RawNotificationEntity
import dev.landen.env.gmail.GmailClient
import dev.landen.env.gmail.MailCards
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedJson
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.FeedMerge
import dev.landen.env.notifications.model.Grouping
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.RunningNote
import dev.landen.env.notifications.model.StatusNote
import dev.landen.env.notifications.model.Section
import dev.landen.env.notifications.model.ShadeSync
import dev.landen.env.todo.DetectInput
import dev.landen.env.ideas.IdeaInput
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves notifications: redact first, then the Raw log, then the Feed row.
 * One notification at a time (a Mutex), so re-posts merge instead of racing.
 * Logs package names and ids only, never text.
 */
class FeedRepository(
    private val db: suspend () -> EnvDatabase,
    private val pipeline: Pipeline,
    private val codes: CodeStore,
    private val todos: TodoRepository? = null,
    /** Quiet apps, Lock Party and safe mode: no to-do suggestions from these. */
    private val skipTodos: (String) -> Boolean = { false },
    private val problems: ProblemLog? = null,
    /** A learned rule decided a notification (for the "caught N times" count). Never allowed to throw. */
    private val onLearnedHit: (String) -> Unit = {},
    /** Calendar ideas. Each new message goes through the prefilter; never allowed to break saving. */
    private val ideas: (suspend (IdeaInput) -> Unit)? = null,
) {
    private val mutex = Mutex()

    data class IngestResult(
        val stored: Boolean,
        val threadKey: String?,
        val feedItemId: Long?,
        val hadCode: Boolean,
        /** The redacted copy (what was saved), for takeover checks. */
        val captured: Captured?,
        val passThrough: Boolean,
        /** It went to the Running row instead of a card. */
        val running: RunningNote? = null,
        val prepared: Pipeline.Prepared? = null,
    )

    private val nothing = IngestResult(false, null, null, false, null, false)

    /**
     * @param source "listener", "active", "sample", or [MAIL] for an email read from the inbox.
     * @param pinCode false when re-reading notifications that are already on the phone.
     */
    suspend fun ingest(raw: Captured, source: String, pinCode: Boolean = true): IngestResult = mutex.withLock {
        // 1. Denylist + code redaction come first, before anything touches storage.
        val prepared = pipeline.prepare(raw) ?: return nothing
        val c = prepared.captured
        val dao = db()

        // 2. Dedupe (on reconnect, getActiveNotifications returns things we already have).
        if (source != "sample" && dao.raw().countSame(c.key, c.postTime) > 0) {
            val known = runCatching { pipeline.normalize(prepared) }.getOrNull()
            if (known?.running != null) leaveCards(dao, c.key)
            return IngestResult(
                false, known?.draft?.threadKey, null, prepared.code != null || prepared.codeRedactedBySystem, c, false,
                running = known?.running, prepared = prepared,
            )
        }

        val hadCode = prepared.code != null || prepared.codeRedactedBySystem
        if (hadCode && pinCode) codes.add(c.label, c.packageName, prepared.code, c.key)

        // 3. Normalize: handler + sorting. Failures fall back to the default handler.
        val normalized = runCatching { pipeline.normalize(prepared) }.getOrElse {
            Log.w(TAG, "normalize failed for ${c.packageName}: ${it.javaClass.simpleName}")
            Pipeline.Normalized(null, "pipeline: ${it.javaClass.simpleName}")
        }
        val draft = normalized.draft
        normalized.learnedRuleId?.let { id -> runCatching { onLearnedHit(id) } }

        val rawId = dao.raw().insert(
            RawNotificationEntity(
                key = c.key,
                packageName = c.packageName,
                appLabel = c.appLabel,
                postTime = c.postTime,
                receivedAt = System.currentTimeMillis(),
                title = c.title,
                json = CapturedJson.encode(c).toString(),
                hadCode = hadCode,
                codeRedactedBySystem = prepared.codeRedactedBySystem,
                handler = draft?.handler,
                handlerError = normalized.handlerError,
                source = source,
                skippedFromFeed = draft == null,
            ),
        )
        if (normalized.running != null) leaveCards(dao, c.key)
        if (draft == null) return IngestResult(true, null, null, hadCode, c, false, running = normalized.running, prepared = prepared)

        // 4. Merge into the Feed row.
        val feed = dao.feed()
        val existing = feed.byThread(draft.threadKey)
        if (existing == null && c.packageName == GmailClient.GMAIL_PACKAGE && source != "sample") {
            twin(dao, c, draft)?.let { other ->
                // The notification's own buttons work on the card from now on, and it leaves with the notification.
                if (source != MAIL) feed.update(other.copy(threadKey = draft.threadKey, lastKey = c.key, preview = other.preview.ifBlank { draft.preview }))
                return IngestResult(true, if (source == MAIL) other.threadKey else draft.threadKey, other.id, hadCode, c, false, prepared = prepared)
            }
        }
        val merged = FeedMerge.merge(
            existing?.let { FeedMerge.RowState(it.unreadCount, it.totalCount, it.latestTime, it.lastMessageTime, it.preview, it.title) },
            draft,
            c.postTime,
        )
        val s = merged.state
        val id: Long
        if (existing == null) {
            id = feed.insert(
                FeedItemEntity(
                    threadKey = draft.threadKey,
                    packageName = c.packageName,
                    appLabel = c.label,
                    section = draft.section.name,
                    sender = draft.sender,
                    conversationId = draft.conversationId,
                    title = s.title,
                    preview = s.preview,
                    isConversation = draft.isConversation,
                    isGroup = draft.isGroup,
                    unreadCount = s.unreadCount,
                    totalCount = s.totalCount,
                    latestTime = s.latestTime,
                    lastMessageTime = s.lastMessageTime,
                    // Nothing in Samsung's panel stands behind an email read from the inbox.
                    lastKey = c.key.takeIf { source != MAIL },
                    passThrough = draft.passThrough,
                    isSample = source == "sample",
                    firstSeen = System.currentTimeMillis(),
                ),
            )
        } else {
            id = existing.id
            // A new message brings a dismissed conversation back. So does the app posting it again
            // after it was cleared in Samsung's panel: if it's in the panel, it's in the Feed.
            val reposted = existing.isDismissed && existing.clearedElsewhere && source != "sample" && source != MAIL
            val revived = merged.newMessages.any { !it.isSelf } || reposted
            feed.update(
                existing.copy(
                    appLabel = c.label,
                    section = draft.section.name,
                    sender = draft.sender ?: existing.sender,
                    title = s.title,
                    preview = s.preview,
                    isGroup = draft.isGroup || existing.isGroup,
                    unreadCount = s.unreadCount,
                    totalCount = s.totalCount,
                    latestTime = s.latestTime,
                    lastMessageTime = s.lastMessageTime,
                    lastKey = if (source == MAIL) existing.lastKey else c.key,
                    passThrough = draft.passThrough,
                    isDismissed = existing.isDismissed && !revived,
                    dismissedAt = if (revived) null else existing.dismissedAt,
                    originalCleared = existing.originalCleared && !revived,
                    clearedElsewhere = existing.clearedElsewhere && !revived,
                ),
            )
        }
        if (merged.newMessages.isNotEmpty()) {
            feed.insertMessages(
                merged.newMessages.map { m ->
                    FeedMessageEntity(
                        feedItemId = id,
                        sender = if (m.isSelf) "You" else (m.sender ?: draft.sender ?: c.label),
                        text = m.text,
                        time = m.time,
                        isSelf = m.isSelf,
                        textHash = Grouping.stableHash(m.text),
                    )
                },
            )
        }
        // 5. To-do suggestions. Never allowed to break saving: a failure is noted in the Raw log.
        val chatter = draft.handler == StatusNote.BATCH
        if (todos != null && !chatter && merged.newMessages.isNotEmpty() && !draft.passThrough && !skipTodos(c.packageName)) {
            runCatching { suggestTodos(c, draft, merged.newMessages, id) }.onFailure { e ->
                Log.w(TAG, "to-do check failed for ${c.packageName}: ${e.javaClass.simpleName}")
                problems?.add("to-do check (${c.packageName})", e)
                runCatching { dao.raw().setHandlerError(rawId, "todo: ${e.javaClass.simpleName}") }
            }
        }
        // 6. Calendar ideas. Apps Lock Party blocks are read like any other; Lock Party's own posts never are.
        // An email from the inbox goes there by itself, with its whole text.
        if (ideas != null && source != MAIL && !chatter && merged.newMessages.isNotEmpty() && !draft.passThrough) {
            runCatching { suggestIdeas(c, draft, merged.newMessages, id, hadCode) }.onFailure { e ->
                Log.w(TAG, "idea check failed for ${c.packageName}: ${e.javaClass.simpleName}")
                problems?.add("calendar idea check (${c.packageName})", e)
            }
        }
        IngestResult(true, draft.threadKey, id, hadCode, c, draft.passThrough, prepared = prepared)
    }

    /** The card this email already has from the other side: its notification, or the inbox. */
    private suspend fun twin(db: EnvDatabase, c: Captured, draft: FeedDraft): FeedItemEntity? {
        val mail = MailCards.isMail(c)
        return db.feed().around(c.packageName, c.postTime - MailCards.CLOSE, c.postTime + MailCards.CLOSE).firstOrNull {
            it.threadKey.startsWith(MailCards.THREADS) != mail && MailCards.same(it.sender, it.title, it.latestTime, draft.sender, draft.title, c.postTime)
        }
    }

    /** An email from the inbox was seen before. */
    suspend fun knowsMail(id: String): Boolean = db().raw().countKey(MailCards.key(id)) > 0

    /** Emails you've read somewhere else leave the Feed, like a notification you dealt with. [unread] = the conversations that aren't read. */
    suspend fun mailRead(unread: Set<String>, now: Long = System.currentTimeMillis()): Int = mutex.withLock {
        val dao = db().feed()
        val keep = unread.map { MailCards.threadKey(it) }.toSet()
        // The inbox is asked about the last week, so an older card says nothing by not being on the list.
        dao.visibleStarting(MailCards.THREADS, now - 6 * DAY).filter { it.threadKey !in keep }.sumOf { dao.dismissHandled(it.id, now) }
    }

    /** Gmail was disconnected. */
    suspend fun forgetMail() = mutex.withLock {
        db().feed().deleteThreadsStarting(MailCards.THREADS)
        db().raw().deleteKeysStarting(MailCards.key(""))
    }

    /** It's in the Running row now, so a card this same notification made earlier goes. */
    private suspend fun leaveCards(db: EnvDatabase, key: String) {
        val card = db.feed().byLastKey(key) ?: return
        if (!card.isDismissed) db.feed().dismissHandled(card.id, System.currentTimeMillis())
    }

    private suspend fun suggestIdeas(c: Captured, draft: FeedDraft, newMessages: List<CapturedMessage>, feedItemId: Long, hadCode: Boolean) {
        val consider = ideas ?: return
        if (draft.isConversation) {
            // A chat that reposts the same notification with one more message: only the new ones count.
            for (m in newMessages.filter { !it.isSelf }.takeLast(3)) {
                consider(
                    IdeaInput(
                        packageName = c.packageName, appLabel = c.label, section = draft.section,
                        sender = m.sender ?: draft.sender, title = draft.title, text = m.text,
                        postTime = m.time.takeIf { it > 0 } ?: c.postTime, isConversation = true, isGroup = draft.isGroup,
                        hadCode = hadCode, threadKey = draft.threadKey, feedItemId = feedItemId,
                    ),
                )
            }
        } else {
            val body = c.bigText?.takeIf { it.isNotBlank() } ?: c.text ?: draft.preview
            consider(
                IdeaInput(
                    packageName = c.packageName, appLabel = c.label, section = draft.section,
                    sender = draft.sender, title = c.title ?: draft.title, text = body,
                    postTime = c.postTime, isConversation = false, hadCode = hadCode,
                    threadKey = draft.threadKey, feedItemId = feedItemId,
                ),
            )
        }
    }

    private suspend fun suggestTodos(c: Captured, draft: FeedDraft, newMessages: List<CapturedMessage>, feedItemId: Long) {
        val repo = todos ?: return
        if (draft.isConversation) {
            for (m in newMessages.filter { !it.isSelf }.takeLast(5)) {
                repo.consider(
                    DetectInput(
                        packageName = c.packageName,
                        appLabel = c.label,
                        section = draft.section,
                        sender = m.sender ?: draft.sender,
                        title = draft.title,
                        text = m.text,
                        postTime = m.time.takeIf { it > 0 } ?: c.postTime,
                        isConversation = true,
                    ),
                    feedItemId,
                )
            }
        } else {
            val body = c.bigText?.takeIf { it.isNotBlank() } ?: c.text ?: draft.preview
            repo.consider(
                DetectInput(
                    packageName = c.packageName,
                    appLabel = c.label,
                    section = draft.section,
                    sender = draft.sender,
                    title = c.title ?: draft.title,
                    text = body,
                    postTime = c.postTime,
                    isConversation = false,
                ),
                feedItemId,
            )
        }
    }

    /** Thread key for a notification we've already saved (used to rebuild the live map on reconnect). */
    private fun existingThreadKey(c: Captured): String? = runCatching {
        pipeline.prepare(c)?.let { pipeline.normalize(it).draft?.threadKey }
    }.getOrNull()

    suspend fun threadKeyFor(c: Captured): String? = mutex.withLock { existingThreadKey(c) }

    /**
     * A notification left Samsung's panel. With sync on and someone having dealt with it, the card
     * leaves the Feed too (it's still under Recently dismissed). With sync off, it's only marked read.
     *
     * @param threadKey the Feed row it belonged to, if we still knew (null after a restart).
     * @param stillShowing whether another notification for that row is still in the panel. Asked
     *   at the moment of the decision, after any re-post queued ahead of this has been saved.
     * @return true when a card was cleared.
     */
    suspend fun onRemoved(
        key: String,
        threadKey: String?,
        reason: Int,
        syncOn: Boolean,
        stillShowing: (String) -> Boolean,
        now: Long = System.currentTimeMillis(),
    ): Boolean = mutex.withLock {
        runCatching {
            val dao = db().feed()
            val row = threadKey?.let { dao.byThread(it) } ?: dao.byLastKey(key) ?: return@runCatching false
            when (ShadeSync.classify(reason)) {
                ShadeSync.Removal.Handled -> when {
                    !syncOn -> { if (row.lastKey == key) dao.markRead(row.id); false }
                    ShadeSync.clearCard(row.toCard(), stillShowing(row.threadKey)) -> dao.dismissHandled(row.id, now) > 0
                    else -> false
                }
                ShadeSync.Removal.Snoozed -> { if (row.lastKey == key) dao.markRead(row.id); false }
                ShadeSync.Removal.Ignore -> false
            }
        }.getOrDefault(false)
    }

    /**
     * After the listener (re)connects: cards whose notification is no longer in the panel were
     * handled while we weren't looking (app update, restart, reboot). Returns how many left.
     */
    suspend fun clearStale(activeKeys: Set<String>, activeThreads: Set<String>, now: Long = System.currentTimeMillis()): Int = mutex.withLock {
        runCatching {
            val dao = db().feed()
            val ids = ShadeSync.staleCards(dao.visibleBackedByShade().map { it.toCard() }, activeKeys, activeThreads)
            ids.sumOf { dao.dismissHandled(it, now) }
        }.getOrDefault(0)
    }

    /** You handled it in the Feed (opened it, cleared all): hide the card the same way the panel would. */
    suspend fun markHandled(id: Long, now: Long = System.currentTimeMillis()) = runCatching { db().feed().dismissHandled(id, now) }

    private fun FeedItemEntity.toCard() = ShadeSync.Card(id, threadKey, lastKey, isDismissed, originalCleared, isSample)

    suspend fun setSection(id: Long, section: Section) = db().feed().setSection(id, section.name)

    suspend fun resection(pkg: String, sender: String?, section: Section) =
        db().feed().resection(pkg, sender, section.name)

    suspend fun purgeAll() {
        db().raw().deleteAll()
        db().feed().deleteAll()
        codes.clear()
    }

    suspend fun purgeRawLog() = db().raw().deleteAll()

    suspend fun clearSamples() {
        db().raw().deleteSamples()
        db().feed().deleteSamples()
    }

    /** Raw log 7 days, Feed 30 days, finished to-dos 30 days. */
    suspend fun cleanup(now: Long = System.currentTimeMillis()) {
        db().raw().deleteOlderThan(now - 7 * DAY)
        db().feed().deleteOlderThan(now - 30 * DAY)
        runCatching { todos?.cleanup(now) }
        runCatching { onCleanup(now) }
    }

    /** Calendar ideas follow the same schedule (set by the container). */
    var onCleanup: suspend (Long) -> Unit = {}

    companion object {
        private const val TAG = "EnvFeed"
        private const val DAY = 24 * 60 * 60_000L

        /** [ingest]'s source for an email read from the inbox. */
        const val MAIL = "gmail"
    }
}
