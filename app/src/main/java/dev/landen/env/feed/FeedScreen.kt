package dev.landen.env.feed

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.home.AppIcon
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.model.Section
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val Dim = Color.White.copy(alpha = 0.6f)
private val Faint = Color.White.copy(alpha = 0.4f)

/**
 * The Feed: sections, newest first, unread counts, Noise collapsed to one line.
 * Tap a row to open it (history, buttons, reply). Swipe to dismiss. Long-press for sorting.
 * The look is a placeholder: your call.
 */
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    onClose: () -> Unit,
    onOpenDismissed: () -> Unit,
    onOpenAccessSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<FeedRow?>(null) }

    LaunchedEffect(Unit) { viewModel.refreshAccess() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .safeDrawingPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Feed", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            TextButton(onClick = viewModel::toggleHidePreviews) { Text(if (state.hidePreviews) "Show previews" else "Hide previews") }
            TextButton(onClick = viewModel::markAllRead) { Text("Read all") }
        }

        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            if (!state.accessOn) {
                item("access") {
                    Banner(
                        text = "Turn on notification access so the Feed can see your notifications. " +
                            "If the switch is greyed out: App info → ⋮ → Allow restricted settings.",
                        button = "Turn on",
                        onClick = onOpenAccessSettings,
                    )
                }
            }
            state.error?.let { err -> item("error") { Banner(err, null) {} } }
            if (state.paused) {
                item("paused") {
                    Banner(
                        text = "Safe mode is on after repeated crashes, so the Feed has stopped collecting. Home still works.",
                        button = "Turn the Feed back on",
                        onClick = viewModel::resumeFromSafeMode,
                    )
                }
            }
            state.notice?.let { n ->
                item("notice") { Text(n, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            }
            items(state.codes, key = { "code-${it.id}" }) { code ->
                CodeCard(code, onCopy = { viewModel.copyCode(code) }, onOpen = { viewModel.openCode(code) })
            }
            if (state.loaded && state.sections.isEmpty() && state.accessOn) {
                item("empty") {
                    Text("Nothing here yet. New notifications land here as they come in.", color = Dim, modifier = Modifier.padding(20.dp))
                }
            }
            for (sec in state.sections) {
                if (sec.section == Section.Noise) {
                    item("noise-header") {
                        NoiseHeader(sec, expanded = state.noiseExpanded, onClick = viewModel::toggleNoise)
                    }
                    if (!state.noiseExpanded) continue
                } else {
                    item("header-${sec.section}") { SectionHeader(sec) }
                }
                items(sec.rows, key = { it.item.id }) { row ->
                    SwipeRow(onDismiss = { viewModel.dismiss(row) }) {
                        FeedRowView(
                            row = row,
                            hidePreviews = state.hidePreviews,
                            expanded = state.expandedId == row.item.id,
                            messages = if (state.expandedId == row.item.id) messages else emptyList(),
                            reply = state.replies[row.item.id],
                            onClick = { viewModel.toggleExpand(row.item) },
                            onLongClick = { menuFor = row },
                            onOpen = { viewModel.open(row) },
                            onAction = { viewModel.runAction(row, it) },
                            onReply = { viewModel.reply(row, it) },
                            onClearReply = { viewModel.clearReplyStatus(row.item.id) },
                        )
                    }
                }
            }
            if (state.held.isNotEmpty()) {
                item("held-header") {
                    HeldHeader(state.held, state.modeName, expanded = state.heldExpanded, onClick = viewModel::toggleHeld)
                }
                if (state.heldExpanded) {
                    items(state.held, key = { "held-${it.item.id}" }) { row ->
                        SwipeRow(onDismiss = { viewModel.dismiss(row) }) {
                            FeedRowView(
                                row = row,
                                hidePreviews = state.hidePreviews,
                                expanded = state.expandedId == row.item.id,
                                messages = if (state.expandedId == row.item.id) messages else emptyList(),
                                reply = state.replies[row.item.id],
                                onClick = { viewModel.toggleExpand(row.item) },
                                onLongClick = { menuFor = row },
                                onOpen = { viewModel.open(row) },
                                onAction = { viewModel.runAction(row, it) },
                                onReply = { viewModel.reply(row, it) },
                                onClearReply = { viewModel.clearReplyStatus(row.item.id) },
                            )
                        }
                    }
                }
            }
            item("footer") {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onOpenDismissed) { Text("Recently dismissed") }
                    TextButton(onClick = onClose) { Text("Back to Home") }
                }
            }
        }
    }

    menuFor?.let { row ->
        RowMenu(
            row = row,
            onDismissMenu = { menuFor = null },
            onMove = { section, wholeApp -> viewModel.moveTo(row.item, section, wholeApp); menuFor = null },
            onToggleQuiet = { viewModel.toggleQuiet(row.item.packageName); menuFor = null },
            onDismissRow = { viewModel.dismiss(row); menuFor = null },
            onAddTodo = { viewModel.addToTodo(row); menuFor = null },
        )
    }
}

@Composable
private fun Banner(text: String, button: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF8B1E1E).copy(alpha = 0.85f))
            .padding(14.dp),
    ) {
        Text(text, color = Color.White, fontSize = 14.sp)
        if (button != null) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onClick) { Text(button) }
        }
    }
}

@Composable
private fun CodeCard(code: CodeStore.ActiveCode, onCopy: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Code from ${code.appLabel}", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 14.sp)
            if (code.digits != null) {
                Text(code.digits, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Text("Android hid the code. Open the app to see it.", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp)
            }
        }
        if (code.digits != null) Button(onClick = onCopy) { Text("Copy") } else Button(onClick = onOpen) { Text("Open") }
    }
}

@Composable
private fun SectionHeader(sec: FeedSection) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)) {
        Text(sec.section.title.uppercase(), color = Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        if (sec.unread > 0) {
            Spacer(Modifier.width(8.dp))
            Text("${sec.unread} new", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun NoiseHeader(sec: FeedSection, expanded: Boolean, onClick: () -> Unit) {
    val apps = sec.rows.map { it.item.appLabel }.distinct().take(3).joinToString(", ")
    val count = sec.rows.sumOf { maxOf(it.item.totalCount, 1) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("NOISE", color = Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Spacer(Modifier.width(8.dp))
        Text("$count from $apps", color = Faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(if (expanded) "Hide" else "Show", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
    }
}

/** Each Feed row is its own rounded card, with a little space between rows. */
private val RowShape = RoundedCornerShape(16.dp)
private val RowColor = Color(0xFF1C1C21)
private val RowColorOpen = Color(0xFF26262D)

@Composable
private fun HeldHeader(rows: List<FeedRow>, modeName: String?, expanded: Boolean, onClick: () -> Unit) {
    val unread = rows.sumOf { it.item.unreadCount }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("HELD FOR LATER", color = Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Spacer(Modifier.width(8.dp))
        val what = "${rows.size} while in ${modeName ?: "this mode"}" + if (unread > 0) " · $unread new" else ""
        Text(what, color = Faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(if (expanded) "Hide" else "Show", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) {
                onDismiss()
                true
            } else false
        },
    )
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        SwipeToDismissBox(
            state = state,
            backgroundContent = {
                // Only drawn while you're actually swiping, so nothing shows through under the text.
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    val alignStart = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                    Box(
                        Modifier.fillMaxSize().clip(RowShape).background(Color(0xFF5A1F1F)).padding(horizontal = 20.dp),
                        contentAlignment = if (alignStart) Alignment.CenterStart else Alignment.CenterEnd,
                    ) { Text("Dismiss", color = Color.White) }
                }
            },
            content = { content() },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun FeedRowView(
    row: FeedRow,
    hidePreviews: Boolean,
    expanded: Boolean,
    messages: List<FeedMessageEntity>,
    reply: ReplyStatus?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onAction: (Int) -> Unit,
    onReply: (String) -> Unit,
    onClearReply: () -> Unit,
) {
    val item = row.item
    val previewHidden = hidePreviews || row.quiet
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .background(if (expanded) RowColorOpen else RowColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            val key = row.iconKey
            if (key != null) AppIcon(key, 30.dp) else Box(Modifier.size(30.dp).clip(CircleShape).background(Faint))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = titleFor(item),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = if (item.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(shortTime(item.latestTime), color = Faint, fontSize = 12.sp)
                }
                val sub = subtitleFor(item)
                if (sub != null && !previewHidden) Text(sub, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = when {
                        row.quiet -> "Notification from ${item.appLabel} (quiet app)"
                        hidePreviews -> item.appLabel
                        else -> item.preview.ifBlank { item.appLabel }
                    },
                    color = if (previewHidden) Faint else Color.White.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    maxLines = if (expanded) 6 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.unreadCount > 0) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 7.dp, vertical = 2.dp),
                ) { Text("${item.unreadCount}", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp) }
            }
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            if (!previewHidden && item.isConversation && messages.size > 1) {
                messages.takeLast(8).forEach { m ->
                    Text(
                        text = "${m.sender}: ${m.text}",
                        color = if (m.isSelf) Dim else Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(start = 42.dp, bottom = 4.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            FlowRow(Modifier.padding(start = 42.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onOpen) { Text("Open") }
                row.available.chips.forEach { chip ->
                    AssistChip(onClick = { onAction(chip.index) }, label = { Text(chip.title) })
                }
            }
            if (!row.quiet) {
                ReplyBox(row, reply, onReply, onClearReply)
            }
            if (item.originalCleared) {
                Text("Original cleared from the shade", color = Faint, fontSize = 12.sp, modifier = Modifier.padding(start = 42.dp, top = 6.dp))
            }
        }
    }
}

@Composable
private fun ReplyBox(row: FeedRow, status: ReplyStatus?, onReply: (String) -> Unit, onClearReply: () -> Unit) {
    val item = row.item
    if (!row.available.canReply) {
        val why = when {
            item.isSample -> "Sample item: no reply."
            item.isConversation -> "Reply isn't available: the notification is gone or the app restarted. Open the app to reply."
            else -> null
        }
        if (why != null) Text(why, color = Faint, fontSize = 12.sp, modifier = Modifier.padding(start = 42.dp, top = 8.dp))
        return
    }
    var text by rememberSaveable(item.id) { mutableStateOf("") }
    Column(Modifier.padding(start = 42.dp, top = 8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; if (status !is ReplyStatus.Sending && status != null) onClearReply() },
            label = { Text("Reply to ${item.title}") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 4,
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Button(
                onClick = { onReply(text); text = "" },
                enabled = text.isNotBlank() && status !is ReplyStatus.Sending,
            ) { Text("Send") }
            Spacer(Modifier.width(12.dp))
            when (status) {
                ReplyStatus.Sending -> Text("Sending…", color = Dim, fontSize = 13.sp)
                is ReplyStatus.Handed -> Text("Handed to ${status.app}. Check the chat to be sure it went.", color = Dim, fontSize = 13.sp)
                is ReplyStatus.Failed -> Text(status.why, color = Color(0xFFFF8A80), fontSize = 13.sp)
                null -> {}
            }
        }
    }
}

@Composable
private fun RowMenu(
    row: FeedRow,
    onDismissMenu: () -> Unit,
    onMove: (Section, Boolean) -> Unit,
    onToggleQuiet: () -> Unit,
    onDismissRow: () -> Unit,
    onAddTodo: () -> Unit,
) {
    val item = row.item
    val who = item.sender ?: item.title
    AlertDialog(
        onDismissRequest = onDismissMenu,
        confirmButton = { TextButton(onClick = onDismissMenu) { Text("Close") } },
        title = { Text(titleFor(item), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text("Move $who to…", color = Dim, fontSize = 13.sp)
                SectionChoices { onMove(it, false) }
                Spacer(Modifier.height(10.dp))
                Text("Move everything from ${item.appLabel} to…", color = Dim, fontSize = 13.sp)
                SectionChoices { onMove(it, true) }
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onToggleQuiet) {
                    Text(if (row.quiet) "Stop keeping ${item.appLabel} quiet" else "Keep ${item.appLabel} quiet (no preview or reply)")
                }
                TextButton(onClick = onAddTodo) { Text("Add to To-do") }
                TextButton(onClick = onDismissRow) { Text("Dismiss") }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionChoices(onPick: (Section) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Section.entries.forEach { s -> AssistChip(onClick = { onPick(s) }, label = { Text(s.title) }) }
    }
}

private fun titleFor(item: FeedItemEntity): String = when {
    item.isConversation -> item.title
    item.packageName.endsWith(".outlook") || item.packageName == "com.google.android.gm" -> item.sender ?: item.title
    else -> item.title
}

/** Email rows show the subject under the sender. */
private fun subtitleFor(item: FeedItemEntity): String? =
    if (!item.isConversation && item.sender != null && item.sender != item.title &&
        (item.packageName.endsWith(".outlook") || item.packageName == "com.google.android.gm")
    ) item.title else null

private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
private val dateFmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

fun shortTime(millis: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val t = Instant.ofEpochMilli(millis).atZone(zone)
    val n = Instant.ofEpochMilli(now).atZone(zone)
    val mins = ChronoUnit.MINUTES.between(t, n)
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}m"
        t.toLocalDate() == n.toLocalDate() -> t.format(timeFmt)
        ChronoUnit.DAYS.between(t.toLocalDate(), n.toLocalDate()) < 7 -> t.format(dayFmt)
        else -> t.format(dateFmt)
    }
}
