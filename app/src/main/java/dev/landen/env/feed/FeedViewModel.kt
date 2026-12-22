package dev.landen.env.feed

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.landen.env.core.AppContainer
import dev.landen.env.core.EnvSettings
import dev.landen.env.modes.ActiveMode
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.NotificationActions
import dev.landen.env.notifications.model.CodeDetector
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnText
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import dev.landen.env.notifications.model.Section
import dev.landen.env.notifications.model.SectionRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ReplyStatus {
    data object Sending : ReplyStatus
    data class Handed(val app: String) : ReplyStatus
    data class Failed(val why: String) : ReplyStatus
}

data class FeedRow(
    val item: FeedItemEntity,
    /** Your "quiet" apps (Lock Party call): no preview, no reply, no buttons. */
    val quiet: Boolean,
    val available: NotificationActions.Available,
    val iconKey: String?,
    /** False for calls, alarms, Lock Party and sign-in codes: the Feed never learns from those. */
    val teachable: Boolean = true,
)

/** What "ones like this" can mean for a card, worked out when you long-press it. */
data class LearnOptions(
    val keywords: List<String>,
    val sender: String?,
    val canKind: Boolean,
) {
    val scopes: List<LearnScope>
        get() = buildList {
            if (canKind) add(LearnScope.Kind)
            if (sender != null) add(LearnScope.Sender)
            add(LearnScope.App)
        }

    companion object {
        fun forItem(item: FeedItemEntity, quiet: Boolean): LearnOptions {
            val text = if (item.isConversation) item.preview else listOf(item.title, item.preview).joinToString("\n")
            val sender = (item.sender ?: item.title.takeIf { item.isConversation })?.trim()?.takeIf { it.isNotEmpty() }
            val names = listOf(item.sender, item.appLabel, if (item.isConversation) item.title else null)
            val kw = if (quiet) emptyList() else LearnText.keywords(text, names)
            return LearnOptions(kw, sender, canKind = kw.isNotEmpty())
        }
    }
}

/** A card the last pick changed, so Undo can put it back. */
data class RowChange(val id: Long, val oldSection: String, val dismissed: Boolean)

data class LearnUndo(val rule: LearnedRule, val replaced: LearnedRule?, val message: String, val changed: List<RowChange>)

data class FeedSection(val section: Section, val rows: List<FeedRow>, val unread: Int)

data class FeedUiState(
    val loaded: Boolean = false,
    val error: String? = null,
    val sections: List<FeedSection> = emptyList(),
    val codes: List<CodeStore.ActiveCode> = emptyList(),
    val hidePreviews: Boolean = false,
    val accessOn: Boolean = true,
    val expandedId: Long? = null,
    val noiseExpanded: Boolean = false,
    val replies: Map<Long, ReplyStatus> = emptyMap(),
    /** M7: rows from sections the current mode holds back, shown collapsed at the bottom. */
    val held: List<FeedRow> = emptyList(),
    val heldExpanded: Boolean = false,
    val modeName: String? = null,
    /** M8 safe mode: the Feed is paused. */
    val paused: Boolean = false,
    val notice: String? = null,
    /** Everything the Feed learned (to show "sorted by something you taught" on a card). */
    val learned: List<LearnedRule> = emptyList(),
    /** Shown for a few seconds after you teach it something. */
    val undo: LearnUndo? = null,
)

private data class Local(
    val expandedId: Long? = null,
    val noiseExpanded: Boolean = false,
    val heldExpanded: Boolean = false,
    val notice: String? = null,
    val replies: Map<Long, ReplyStatus> = emptyMap(),
    val error: String? = null,
    val accessOn: Boolean = true,
    val undo: LearnUndo? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModel(private val c: AppContainer, private val context: Context) : ViewModel() {

    private val local = MutableStateFlow(Local(accessOn = accessEnabled()))

    /** Opened off the main thread, only when the Feed is looked at. */
    private val items = flow { emitAll(c.database().feed().observeVisible()) }
        .catch { e ->
            local.update { it.copy(error = "Couldn't open the Feed's storage (${e.javaClass.simpleName}). Home still works.") }
            emit(emptyList())
        }

    private data class Ctx(val settings: EnvSettings, val mode: ActiveMode, val paused: Boolean)

    private val ctx = combine(c.settings.state, c.modes.active, c.safeMode.on) { s, m, p -> Ctx(s, m, p) }

    val state: StateFlow<FeedUiState> = combine(items, ctx, c.live.version, c.codes.codes, local) { list, x, _, codes, l ->
        val s = x.settings
        val iconKeys = c.apps.apps.value.groupBy { it.packageName }.mapValues { it.value.first().key }
        val lockParty = c.lockPartyPackage()
        val rows = list.map { item ->
            val quiet = item.packageName in s.quietApps
            FeedRow(
                item = item,
                quiet = quiet,
                available = if (quiet) NotificationActions.Available(false, null, emptyList(), false) else c.actions.available(item),
                iconKey = iconKeys[item.packageName],
                teachable = isTeachable(item, lockParty),
            )
        }
        val breakthrough = x.mode.mode.breakthrough
        fun sectionOf(r: FeedRow) = Section.parse(r.item.section) ?: Section.Updates
        val (shown, held) = rows.partition { sectionOf(it) == Section.Noise || sectionOf(it) in breakthrough }
        val sections = Section.entries.mapNotNull { sec ->
            val r = shown.filter { sectionOf(it) == sec }
            if (r.isEmpty()) null else FeedSection(sec, r, r.sumOf { it.item.unreadCount })
        }
        FeedUiState(
            held = held,
            heldExpanded = l.heldExpanded,
            modeName = x.mode.mode.name.takeIf { held.isNotEmpty() },
            paused = x.paused,
            notice = l.notice,
            loaded = true,
            error = l.error,
            sections = sections,
            codes = codes,
            hidePreviews = s.hidePreviews,
            accessOn = l.accessOn,
            expandedId = l.expandedId,
            noiseExpanded = l.noiseExpanded,
            replies = l.replies,
            learned = s.learnedRules,
            undo = l.undo,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedUiState())

    /** The open row's message history, newest last. */
    val messages: StateFlow<List<FeedMessageEntity>> = local.map { it.expandedId }
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else flow { emitAll(c.database().feed().observeMessages(id)) }.map { it.reversed() } }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun accessEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun refreshAccess() = local.update { it.copy(accessOn = accessEnabled()) }

    fun toggleExpand(item: FeedItemEntity) {
        val open = local.value.expandedId != item.id
        local.update { it.copy(expandedId = if (open) item.id else null) }
        if (open && item.unreadCount > 0) io { c.database().feed().markRead(item.id) }
    }

    fun toggleNoise() = local.update { it.copy(noiseExpanded = !it.noiseExpanded) }

    fun toggleHeld() = local.update { it.copy(heldExpanded = !it.heldExpanded) }

    fun resumeFromSafeMode() {
        c.safeMode.set(false)
        c.modes.refreshSoon()
    }

    /** Long-press menu: "Add to To-do". Quiet apps get a plain title (no preview text). */
    fun addToTodo(row: FeedRow) {
        val item = row.item
        val title = if (row.quiet) "Check ${item.appLabel}" else listOf(item.title, item.preview).filter { it.isNotBlank() }.distinct().joinToString(": ").take(140)
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { c.todos.addManual(title, item.id, item.packageName) }.getOrNull() != null
            local.update { it.copy(notice = if (ok) "Added to To-do" else "Couldn't add that to To-do") }
            kotlinx.coroutines.delay(3_000)
            local.update { it.copy(notice = null) }
        }
    }

    fun open(row: FeedRow) {
        val item = row.item
        if (row.quiet) c.launchPackage(item.packageName) else c.actions.open(item)
        // App scope, not the screen's: the over-any-app Feed closes right after opening something.
        c.appScope.launch(Dispatchers.IO) {
            // Like tapping it in Samsung's panel: the notification and the card are done.
            val tapClears = !row.quiet && c.settings.current.shadeSync &&
                c.actions.clearOriginal(item, c.listener, c.lockPartyPackage(), onlyIfTapClears = true)
            runCatching { if (tapClears) c.feedRepository.markHandled(item.id) else c.database().feed().markRead(item.id) }
        }
        if (local.value.expandedId == item.id) local.update { it.copy(expandedId = null) }
    }

    fun reply(row: FeedRow, text: String) {
        if (row.quiet || text.isBlank()) return
        val id = row.item.id
        local.update { it.copy(replies = it.replies + (id to ReplyStatus.Sending)) }
        viewModelScope.launch(Dispatchers.Default) {
            val status = when (val r = c.actions.reply(row.item, text.trim())) {
                NotificationActions.ReplyResult.Handed -> ReplyStatus.Handed(row.item.appLabel)
                is NotificationActions.ReplyResult.Failed -> ReplyStatus.Failed(r.why)
            }
            local.update { it.copy(replies = it.replies + (id to status)) }
        }
        io { c.database().feed().markRead(id) }
    }

    fun clearReplyStatus(id: Long) = local.update { it.copy(replies = it.replies - id) }

    fun runAction(row: FeedRow, index: Int) {
        if (row.quiet) return
        c.actions.runAction(row.item, index)
        io { c.database().feed().markRead(row.item.id) }
    }

    fun dismiss(row: FeedRow) {
        val item = row.item
        io {
            c.database().feed().dismiss(item.id, System.currentTimeMillis())
            val s = c.settings.current
            if ((s.shadeSync || s.clearOriginalOnDismiss) &&
                c.actions.clearOriginal(item, c.listener, c.lockPartyPackage())
            ) c.database().feed().markOriginalCleared(item.id)
        }
        if (local.value.expandedId == item.id) local.update { it.copy(expandedId = null) }
    }

    fun markAllRead() = io { c.database().feed().markAllRead() }

    /**
     * "Clear all", like Samsung's panel: every card showing (not the ones held by a mode) goes to
     * Recently dismissed, and with sync on their notifications leave the panel too.
     */
    fun clearAll() {
        val rows = state.value.sections.flatMap { it.rows }.map { it.item }
        if (rows.isEmpty()) return
        local.update { it.copy(expandedId = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val s = c.settings.current
            val now = System.currentTimeMillis()
            val lockParty = c.lockPartyPackage()
            var n = 0
            runCatching {
                val dao = c.database().feed()
                for (item in rows) {
                    dao.dismiss(item.id, now)
                    n++
                    if ((s.shadeSync || s.clearOriginalOnDismiss) && c.actions.clearOriginal(item, c.listener, lockParty)) {
                        dao.markOriginalCleared(item.id)
                    }
                }
            }
            local.update { it.copy(notice = "Cleared $n. They're under Recently dismissed if you need one back.") }
            kotlinx.coroutines.delay(3_500)
            local.update { it.copy(notice = null) }
        }
    }

    fun toggleHidePreviews() = c.settings.update { it.copy(hidePreviews = !it.hidePreviews) }

    /** "Move to..." from the row menu: saves a rule (first match wins) and re-sorts existing rows. */
    fun moveTo(item: FeedItemEntity, section: Section, wholeApp: Boolean) {
        val sender = if (wholeApp) null else (item.sender ?: item.title)
        val rule = SectionRule(packageName = item.packageName, sender = sender, section = section)
        c.settings.update { s ->
            val others = s.userRules.filterNot { it.packageName == rule.packageName && it.sender == rule.sender }
            s.copy(userRules = listOf(rule) + others)
        }
        io { c.feedRepository.resection(item.packageName, sender, section) }
    }

    // --- Long-press learning ---

    private fun isTeachable(item: FeedItemEntity, lockParty: String?): Boolean =
        !item.passThrough && item.packageName != lockParty &&
            !item.preview.contains(CodeDetector.PLACEHOLDER) && !item.title.contains(CodeDetector.PLACEHOLDER)

    /**
     * "Don't show ones like this" and friends: saves a rule (newest wins over an older one for the
     * same thing), applies it to the cards already in the Feed, and offers Undo for a few seconds.
     */
    fun learn(row: FeedRow, action: LearnAction, scope: LearnScope, keywords: List<String>) {
        val item = row.item
        if (!row.teachable) return
        val opts = LearnOptions.forItem(item, row.quiet)
        val now = System.currentTimeMillis()
        val rule = LearnedRule(
            id = "r" + now.toString(36) + (100..999).random(),
            packageName = item.packageName,
            appLabel = item.appLabel,
            scope = scope,
            sender = opts.sender,
            keywords = keywords.map { it.lowercase() }.distinct(),
            action = action,
            createdAt = now,
        )
        if (scope == LearnScope.Kind && rule.keywords.isEmpty()) return
        if (scope == LearnScope.Sender && rule.sender == null) return
        var replaced: LearnedRule? = null
        c.settings.update { s ->
            replaced = s.learnedRules.firstOrNull { it.sameTarget(rule) }
            s.copy(learnedRules = listOf(rule) + s.learnedRules.filterNot { it.sameTarget(rule) })
        }
        val lockParty = c.lockPartyPackage()
        val visible = (state.value.sections.flatMap { it.rows } + state.value.held).map { it.item }.distinctBy { it.id }
        viewModelScope.launch(Dispatchers.IO) {
            val targets = (visible.filter { other ->
                other.id != item.id && isTeachable(other, lockParty) &&
                    rule.matches(other.packageName, other.sender, other.title, listOf(other.title, other.preview).joinToString("\n"))
            } + item)
            val section = LearnedRules.sectionFor(action)
            val changes = targets.map { RowChange(it.id, it.section, dismissed = action == LearnAction.Hide) }
            runCatching {
                val dao = c.database().feed()
                targets.forEach { t ->
                    if (action == LearnAction.Hide) dao.dismiss(t.id, now) else if (section != null) dao.setSection(t.id, section.name)
                }
            }
            val what = when (action) {
                LearnAction.Hide -> "won't show in the Feed"
                LearnAction.Quiet -> "will go to Noise"
                LearnAction.Important -> "will go to People"
            }
            val more = if (changes.size > 1) " ${changes.size} cards changed." else ""
            val undo = LearnUndo(rule, replaced, "Got it. Ones like this $what.$more", changes)
            local.update { it.copy(undo = undo, expandedId = if (action == LearnAction.Hide && it.expandedId == item.id) null else it.expandedId) }
            kotlinx.coroutines.delay(7_000)
            local.update { if (it.undo?.rule?.id == rule.id) it.copy(undo = null) else it }
        }
    }

    fun undoLearn() {
        val u = local.value.undo ?: return
        local.update { it.copy(undo = null) }
        c.settings.update { s ->
            val without = s.learnedRules.filterNot { it.id == u.rule.id }
            s.copy(learnedRules = listOfNotNull(u.replaced) + without)
        }
        c.learnedStats.forget(u.rule.id)
        io {
            val dao = c.database().feed()
            u.changed.forEach { ch ->
                if (ch.dismissed) dao.restore(ch.id)
                dao.setSection(ch.id, ch.oldSection)
            }
        }
    }

    fun dismissUndo() = local.update { it.copy(undo = null) }

    /** "Forget this" on a card that a learned rule sorted. Cards already moved stay where they are. */
    fun forgetRule(id: String) {
        c.settings.update { s -> s.copy(learnedRules = s.learnedRules.filterNot { it.id == id }) }
        c.learnedStats.forget(id)
        viewModelScope.launch {
            local.update { it.copy(notice = "Forgotten. New ones sort like before.") }
            kotlinx.coroutines.delay(3_000)
            local.update { it.copy(notice = null) }
        }
    }

    /** M12: a chat switched off for calendar ideas never reaches the prefilter. Its waiting cards go too. */
    fun toggleScan(row: FeedRow) {
        val key = row.item.threadKey
        val off = key in c.settings.current.ideasSkipChats
        c.settings.update { s -> s.copy(ideasSkipChats = if (off) s.ideasSkipChats - key else s.ideasSkipChats + key) }
        if (!off) viewModelScope.launch(Dispatchers.IO) { runCatching { c.ideas.dropWaitingFrom(key) } }
    }

    fun isScanOff(row: FeedRow): Boolean = row.item.threadKey in c.settings.current.ideasSkipChats

    fun toggleQuiet(pkg: String) = c.settings.update { s ->
        s.copy(quietApps = if (pkg in s.quietApps) s.quietApps - pkg else s.quietApps + pkg)
    }

    fun copyCode(code: CodeStore.ActiveCode) = c.codes.copy(code)

    fun openCode(code: CodeStore.ActiveCode) {
        val pi = c.live.get(code.notificationKey)?.sbn?.notification?.contentIntent
        if (pi == null || !dev.landen.env.core.PendingIntents.sendFromForeground(context, pi)) c.launchPackage(code.packageName)
    }

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { block() } }
    }

    companion object {
        fun factory(container: AppContainer, context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer { FeedViewModel(container, context.applicationContext) }
        }
    }
}
