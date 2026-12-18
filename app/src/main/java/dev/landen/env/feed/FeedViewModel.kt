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
)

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
)

private data class Local(
    val expandedId: Long? = null,
    val noiseExpanded: Boolean = false,
    val heldExpanded: Boolean = false,
    val notice: String? = null,
    val replies: Map<Long, ReplyStatus> = emptyMap(),
    val error: String? = null,
    val accessOn: Boolean = true,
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
        val rows = list.map { item ->
            val quiet = item.packageName in s.quietApps
            FeedRow(
                item = item,
                quiet = quiet,
                available = if (quiet) NotificationActions.Available(false, null, emptyList(), false) else c.actions.available(item),
                iconKey = iconKeys[item.packageName],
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
        if (row.quiet) c.launchPackage(row.item.packageName) else c.actions.open(row.item)
        io { c.database().feed().markRead(row.item.id) }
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
            if (c.settings.current.clearOriginalOnDismiss &&
                c.actions.clearOriginal(item, c.listener, c.lockPartyPackage())
            ) c.database().feed().markOriginalCleared(item.id)
        }
        if (local.value.expandedId == item.id) local.update { it.copy(expandedId = null) }
    }

    fun markAllRead() = io { c.database().feed().markAllRead() }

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
