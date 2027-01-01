package dev.landen.env.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.rememberZone
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.gmail.GmailState
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnChoice
import dev.landen.env.notifications.model.Section

/** Everything you can do from the Feed. Plain lambdas so the Feed can be drawn without a ViewModel. */
class FeedActions(
    val onClose: () -> Unit = {},
    val onOpenDismissed: () -> Unit = {},
    val onOpenAccessSettings: () -> Unit = {},
    val onToggleExpand: (FeedRow) -> Unit = {},
    val onToggleNoise: () -> Unit = {},
    val onToggleHeld: () -> Unit = {},
    val onOpen: (FeedRow) -> Unit = {},
    val onAction: (FeedRow, Int) -> Unit = { _, _ -> },
    val onReply: (FeedRow, String) -> Unit = { _, _ -> },
    val onClearReply: (Long) -> Unit = {},
    val onDismiss: (FeedRow) -> Unit = {},
    val onMove: (FeedRow, Section, Boolean) -> Unit = { _, _, _ -> },
    val onToggleQuiet: (FeedRow) -> Unit = {},
    val onAddTodo: (FeedRow) -> Unit = {},
    val onMarkAllRead: () -> Unit = {},
    val onClearAll: () -> Unit = {},
    val onToggleHidePreviews: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onCopyCode: (CodeStore.ActiveCode) -> Unit = {},
    val onOpenCode: (CodeStore.ActiveCode) -> Unit = {},
    val onFixGmail: () -> Unit = {},
    val onLearn: (FeedRow, LearnAction, LearnChoice) -> Unit = { _, _, _ -> },
    // --- The Running row ---
    val onOpenRunning: (RunningRow) -> Unit = {},
    val onRunningAction: (RunningRow, Int) -> Unit = { _, _ -> },
    val onSetPanelHidden: (RunningRow, Boolean) -> Unit = { _, _ -> },
    val onHideRunning: (RunningRow) -> Unit = {},
    val onNotPersistent: (RunningRow) -> Unit = {},
    val onOpenMusic: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onNextSong: () -> Unit = {},
    val onPreviousSong: () -> Unit = {},
    val onUndoLearn: () -> Unit = {},
    val onDismissUndo: () -> Unit = {},
    val onForgetRule: (String) -> Unit = {},
    val onOpenLearned: () -> Unit = {},
    /** M12: "Don't scan this chat" for calendar ideas (or read it again). */
    val onToggleScan: (FeedRow) -> Unit = {},
    val isScanOff: (FeedRow) -> Boolean = { false },
)

/**
 * The Feed (swipe down on Home, or pull the edge handle over any app). Tap a card to open it:
 * the conversation, the app's buttons and a reply bar. Swipe a card sideways to dismiss it.
 * Hold it for what to do with ones like it (hide, persistent, quiet, important). Things that are still running have
 * their own row at the top ([RunningSection]).
 *
 * [onAfterOpen] runs after something opens an app (used by the edge handle's Feed to close itself).
 */
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    onClose: () -> Unit,
    onOpenDismissed: () -> Unit,
    onOpenAccessSettings: () -> Unit,
    gmail: GmailState? = null,
    onFixGmail: () -> Unit = {},
    onAfterOpen: () -> Unit = {},
    onOpenLearned: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshAccess() }
    WhileVisible { viewModel.watchRunning() }
    val actions = remember(viewModel, onClose, onOpenDismissed, onOpenAccessSettings, onFixGmail, onAfterOpen, onOpenLearned) {
        FeedActions(
            onClose = onClose,
            onOpenDismissed = onOpenDismissed,
            onOpenAccessSettings = onOpenAccessSettings,
            onToggleExpand = { viewModel.toggleExpand(it.item) },
            onToggleNoise = viewModel::toggleNoise,
            onToggleHeld = viewModel::toggleHeld,
            onOpen = { viewModel.open(it); onAfterOpen() },
            onAction = { row, i -> viewModel.runAction(row, i) },
            onReply = { row, text -> viewModel.reply(row, text) },
            onClearReply = viewModel::clearReplyStatus,
            onDismiss = viewModel::dismiss,
            onMove = { row, section, whole -> viewModel.moveTo(row.item, section, whole) },
            onToggleQuiet = { viewModel.toggleQuiet(it.item.packageName) },
            onAddTodo = viewModel::addToTodo,
            onMarkAllRead = viewModel::markAllRead,
            onClearAll = viewModel::clearAll,
            onToggleHidePreviews = viewModel::toggleHidePreviews,
            onResume = viewModel::resumeFromSafeMode,
            onCopyCode = viewModel::copyCode,
            onOpenCode = { viewModel.openCode(it); onAfterOpen() },
            onFixGmail = onFixGmail,
            onLearn = viewModel::learn,
            onOpenRunning = { viewModel.openRunning(it); onAfterOpen() },
            onRunningAction = viewModel::runRunning,
            onSetPanelHidden = { row, hide -> viewModel.setPanelHidden(row.note.packageName, hide) },
            onHideRunning = viewModel::hideRunning,
            onNotPersistent = viewModel::notPersistent,
            onOpenMusic = { viewModel.openMusic(); onAfterOpen() },
            onPlayPause = viewModel::playPause,
            onNextSong = viewModel::nextSong,
            onPreviousSong = viewModel::previousSong,
            onUndoLearn = viewModel::undoLearn,
            onDismissUndo = viewModel::dismissUndo,
            onForgetRule = viewModel::forgetRule,
            onOpenLearned = onOpenLearned,
            onToggleScan = viewModel::toggleScan,
            isScanOff = viewModel::isScanOff,
        )
    }
    FeedContent(state, messages, gmail, actions)
}

@Composable
fun FeedContent(state: FeedUiState, messages: List<FeedMessageEntity>, gmail: GmailState?, actions: FeedActions) {
    var menuFor by remember { mutableStateOf<FeedRow?>(null) }
    var runningMenuFor by remember { mutableStateOf<String?>(null) }
    var overflow by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val unread = state.sections.filter { it.section != Section.Noise }.sumOf { it.unread }
    val subtitle = buildList {
        add(if (unread > 0) "$unread new" else "All caught up")
        if (state.held.isNotEmpty()) add("${state.held.size} held for ${state.modeName ?: "this mode"}")
    }.joinToString(" · ")

    Box(Modifier.fillMaxSize()) {
    EnvPanel(
        title = "Feed",
        subtitle = subtitle,
        onBack = actions.onClose,
        actions = {
            if (state.sections.isNotEmpty()) {
                IconButton(onClick = { haptics.confirm(); actions.onClearAll() }) {
                    Icon(EnvIcons.ClearAll, contentDescription = "Clear all")
                }
            }
            if (unread > 0) {
                IconButton(onClick = { haptics.tick(); actions.onMarkAllRead() }) {
                    Icon(Icons.Filled.Done, contentDescription = "Mark all read")
                }
            }
            Box {
                IconButton(onClick = { overflow = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                    DropdownMenuItem(text = { Text(if (state.hidePreviews) "Show previews" else "Hide previews") }, onClick = { overflow = false; actions.onToggleHidePreviews() })
                    DropdownMenuItem(text = { Text("Recently dismissed") }, onClick = { overflow = false; actions.onOpenDismissed() })
                    DropdownMenuItem(text = { Text("What I've learned") }, onClick = { overflow = false; actions.onOpenLearned() })
                }
            }
        },
    ) {
        // The times on the cards, after you travel.
        key(rememberZone()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            if (!state.accessOn) {
                item("access") {
                    Notice(
                        title = "Notification access is off",
                        text = "Turn it on so the Feed can see your notifications. If the switch is greyed out: App info → ⋮ → Allow restricted settings.",
                        tone = Tone.Error,
                        action = "Turn on",
                        onAction = actions.onOpenAccessSettings,
                    )
                }
            }
            state.error?.let { err -> item("error") { Notice(err, tone = Tone.Error) } }
            if (state.paused) {
                item("paused") {
                    Notice(
                        title = "Safe mode is on",
                        text = "The app crashed a few times, so the Feed stopped collecting. Home still works.",
                        tone = Tone.Warning,
                        action = "Turn the Feed back on",
                        onAction = actions.onResume,
                    )
                }
            }
            state.notice?.let { n -> item("notice") { Notice(n, tone = Tone.Success) } }
            items(state.codes, key = { "code-${it.id}" }) { code ->
                CodeCard(code, onCopy = { haptics.confirm(); actions.onCopyCode(code) }, onOpen = { actions.onOpenCode(code) })
            }
            if (state.running.isNotEmpty() || state.music != null) {
                item("running") {
                    RunningSection(state.running, state.music, actions, onMenu = { haptics.longPress(); runningMenuFor = it.note.key })
                }
            }
            if (gmail != null && gmail.on && (gmail.needsReconnect || gmail.stuck)) {
                item("gmail") { GmailNotice(gmail, actions.onFixGmail) }
            }
            if (state.loaded && state.sections.isEmpty() && state.held.isEmpty() && state.accessOn) {
                item("empty") {
                    EmptyState(
                        icon = EnvIcons.Inbox,
                        title = "Nothing new",
                        body = "Notifications land here as they come in, sorted into People, School, Updates and the rest.",
                    )
                }
            }
            for (sec in state.sections) {
                if (sec.section == Section.Noise) {
                    item("noise-header") {
                        val apps = sec.rows.map { it.item.appLabel }.distinct().take(3).joinToString(", ")
                        val count = sec.rows.sumOf { maxOf(it.item.totalCount, 1) }
                        FoldRow("Noise", "$count from $apps", state.noiseExpanded, actions.onToggleNoise)
                    }
                    if (!state.noiseExpanded) continue
                } else {
                    item("header-${sec.section}") {
                        SectionLabel(sec.section.title, trailing = if (sec.unread > 0) "${sec.unread} new" else null, trailingColor = MaterialTheme.colorScheme.primary)
                    }
                }
                items(sec.rows, key = { it.item.id }) { row ->
                    FeedCard(row, state, messages, actions, onMenu = { haptics.longPress(); menuFor = row })
                }
            }
            if (state.held.isNotEmpty()) {
                item("held-header") {
                    val heldUnread = state.held.sumOf { it.item.unreadCount }
                    val what = "${state.held.size} while ${state.modeName ?: "this mode"} is on" + if (heldUnread > 0) " · $heldUnread new" else ""
                    FoldRow("Held for later", what, state.heldExpanded, actions.onToggleHeld)
                }
                if (state.heldExpanded) {
                    items(state.held, key = { "held-${it.item.id}" }) { row ->
                        FeedCard(row, state, messages, actions, onMenu = { haptics.longPress(); menuFor = row })
                    }
                }
            }
        }
        }
    }

        UndoBar(
            undo = state.undo,
            onUndo = { haptics.tick(); actions.onUndoLearn() },
            onClose = actions.onDismissUndo,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Looked up each time, so the switch shows what it's set to (and the menu goes when the thing stops).
    state.running.firstOrNull { it.note.key == runningMenuFor }?.let { row ->
        RunningSheet(
            row = row,
            onClose = { runningMenuFor = null },
            onOpen = { runningMenuFor = null; actions.onOpenRunning(row) },
            onAction = { i -> actions.onRunningAction(row, i); runningMenuFor = null },
            onSetHidden = { hide -> haptics.tick(); actions.onSetPanelHidden(row, hide) },
            onHideHere = { haptics.confirm(); actions.onHideRunning(row); runningMenuFor = null },
            onNotPersistent = { haptics.confirm(); actions.onNotPersistent(row); runningMenuFor = null },
        )
    }

    menuFor?.let { row ->
        LearnSheet(
            row = row,
            learned = state.learned,
            onClose = { menuFor = null },
            onLearn = { action, choice -> haptics.confirm(); actions.onLearn(row, action, choice); menuFor = null },
            onForget = { id -> actions.onForgetRule(id); menuFor = null },
            onOpenLearned = { menuFor = null; actions.onOpenLearned() },
            onMove = { section, wholeApp -> actions.onMove(row, section, wholeApp); menuFor = null },
            onToggleQuiet = { actions.onToggleQuiet(row); menuFor = null },
            onDismissRow = { actions.onDismiss(row); menuFor = null },
            onAddTodo = { actions.onAddTodo(row); menuFor = null },
            scanOff = actions.isScanOff(row),
            onToggleScan = { actions.onToggleScan(row); menuFor = null },
        )
    }
}
