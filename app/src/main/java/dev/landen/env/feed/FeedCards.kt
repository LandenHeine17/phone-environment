package dev.landen.env.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.CountBadge
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.overPicture
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.gmail.GmailState
import dev.landen.env.gmail.MailItem
import dev.landen.env.home.AppIcon
import dev.landen.env.notifications.CodeStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
internal fun FeedCard(row: FeedRow, state: FeedUiState, messages: List<FeedMessageEntity>, actions: FeedActions, onMenu: () -> Unit) {
    val expanded = state.expandedId == row.item.id
    SwipeRow(onDismiss = { actions.onDismiss(row) }) {
        FeedRowView(
            row = row,
            hidePreviews = state.hidePreviews,
            expanded = expanded,
            messages = if (expanded) messages else emptyList(),
            reply = state.replies[row.item.id],
            onClick = { actions.onToggleExpand(row) },
            onLongClick = onMenu,
            onOpen = { actions.onOpen(row) },
            onAction = { actions.onAction(row, it) },
            onReply = { actions.onReply(row, it) },
            onClearReply = { actions.onClearReply(row.item.id) },
        )
    }
}

/** "Noise · 12 from Temu, Duolingo" with a chevron; tap to show or hide. */
@Composable
internal fun FoldRow(title: String, detail: String, expanded: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.overPicture())
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "Hide" else "Show",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun CodeCard(code: CodeStore.ActiveCode, onCopy: () -> Unit, onOpen: () -> Unit) {
    EnvCard(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Code from ${code.appLabel}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (code.digits != null) {
                    Text(code.digits, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer, letterSpacing = MaterialTheme.typography.headlineMedium.letterSpacing)
                } else {
                    Text("Android hid the code. Open the app to see it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            if (code.digits != null) Button(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Copy") }
            else Button(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open") }
        }
    }
}

/** Your personal Gmail's unread inbox (Settings → Accounts and AI → Gmail). Tap to open Gmail. */
@Composable
internal fun GmailCard(g: GmailState, onOpen: () -> Unit, onFix: () -> Unit) {
    if (g.needsReconnect) {
        Notice("Google wants you to sign in to Gmail again.", tone = Tone.Warning, action = "Reconnect", onAction = onFix)
        return
    }
    EnvCard(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFEA4335).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(EnvIcons.Inbox, contentDescription = null, tint = Color(0xFFFF8A7A), modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Personal email", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    when {
                        g.loading && g.updatedAt == 0L -> "Checking…"
                        g.unread == 0 -> "Inbox zero"
                        else -> "${g.unread}${if (g.more) "+" else ""} unread" + (g.email?.let { " · $it" } ?: "")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (g.unread > 0) CountBadge(g.unread)
        }
        g.items.take(4).forEach { m -> MailLine(m) }
        g.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun MailLine(m: MailItem) {
    Row(Modifier.padding(top = 10.dp, start = 54.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(m.from, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.subject, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (m.time > 0) Text(shortTime(m.time), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeRow(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val haptics = rememberHaptics()
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) {
                haptics.tick()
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
                        Modifier.fillMaxSize().clip(FeedCardShape).background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                        contentAlignment = if (alignStart) Alignment.CenterStart else Alignment.CenterEnd,
                    ) { Text("Dismiss", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer) }
                }
            },
            content = { content() },
        )
    }
}

private val FeedCardShape = RoundedCornerShape(22.dp)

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
    val scheme = MaterialTheme.colorScheme
    val unread = item.unreadCount > 0
    Column(
        Modifier
            .fillMaxWidth()
            .clip(FeedCardShape)
            .background((if (expanded) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh).overPicture())
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .animateContentSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box {
                val key = row.iconKey
                if (key != null) AppIcon(key, 40.dp)
                else Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.surfaceVariant))
                if (unread) {
                    Box(
                        Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(2.dp)
                            .clip(CircleShape).background(scheme.primary),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = titleFor(item),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(shortTime(item.latestTime), style = MaterialTheme.typography.labelMedium, color = if (unread) scheme.primary else scheme.onSurfaceVariant)
                }
                val sub = subtitleFor(item)
                if (sub != null && !previewHidden) {
                    Text(sub, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // In a conversation the bubbles below show the text, so the preview stays one line.
                val showBubbles = expanded && !previewHidden && item.isConversation && messages.size > 1
                if (!showBubbles) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = when {
                                row.quiet -> "Notification from ${item.appLabel} (quiet app)"
                                hidePreviews -> item.appLabel
                                else -> item.preview.ifBlank { item.appLabel }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (previewHidden) scheme.onSurfaceVariant.copy(alpha = 0.7f) else scheme.onSurfaceVariant,
                            maxLines = if (expanded) 8 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.unreadCount > 1) {
                            Spacer(Modifier.width(8.dp))
                            CountBadge(item.unreadCount)
                        }
                    }
                } else if (!expanded || item.unreadCount <= 1) {
                    Text(item.appLabel, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }

        AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 12.dp)) {
                if (!previewHidden && item.isConversation && messages.size > 1) {
                    val group = messages.map { it.sender }.filter { it.isNotBlank() }.distinct().size > 2
                    messages.takeLast(10).forEach { m -> Bubble(m, showName = group) }
                    Spacer(Modifier.height(6.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(onClick = onOpen, modifier = Modifier.heightIn(min = 44.dp)) { Text("Open ${item.appLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    row.available.chips.forEach { chip ->
                        AssistChip(
                            onClick = { onAction(chip.index) },
                            label = { Text(chip.title) },
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = AssistChipDefaults.assistChipColors(labelColor = scheme.onSurface),
                        )
                    }
                }
                if (!row.quiet) ReplyBar(row, reply, onReply, onClearReply)
                if (item.originalCleared) {
                    Text("Original cleared from the shade", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

/** One message in a conversation: theirs on the left, yours on the right. */
@Composable
private fun Bubble(m: FeedMessageEntity, showName: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = if (m.isSelf) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier
                .widthIn(max = 290.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (m.isSelf) 18.dp else 6.dp,
                        bottomEnd = if (m.isSelf) 6.dp else 18.dp,
                    ),
                )
                .background(if (m.isSelf) scheme.primaryContainer else scheme.surfaceContainerLow)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            if (showName && !m.isSelf && m.sender.isNotBlank()) {
                Text(m.sender, style = MaterialTheme.typography.labelMedium, color = scheme.primary)
            }
            Text(m.text, style = MaterialTheme.typography.bodyLarge, color = if (m.isSelf) scheme.onPrimaryContainer else scheme.onSurface)
        }
    }
}

/** Messaging-style reply: a rounded field with the send button inside it. */
@Composable
private fun ReplyBar(row: FeedRow, status: ReplyStatus?, onReply: (String) -> Unit, onClearReply: () -> Unit) {
    val item = row.item
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    if (!row.available.canReply) {
        val why = when {
            item.isSample -> "Sample item: no reply."
            item.isConversation -> "Reply isn't available any more (the notification is gone or the app restarted). Open the app to reply."
            else -> null
        }
        if (why != null) Text(why, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        return
    }
    var text by rememberSaveable(item.id) { mutableStateOf("") }
    val sending = status is ReplyStatus.Sending
    Column(Modifier.padding(top = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainerLow).padding(start = 4.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = text,
                onValueChange = { text = it; if (!sending && status != null) onClearReply() },
                placeholder = { Text("Reply to ${item.sender ?: item.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                maxLines = 5,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            FilledIconButton(
                onClick = { haptics.confirm(); onReply(text); text = "" },
                enabled = text.isNotBlank() && !sending,
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", modifier = Modifier.size(20.dp))
            }
        }
        val line = when (status) {
            ReplyStatus.Sending -> "Sending…" to scheme.onSurfaceVariant
            is ReplyStatus.Handed -> "Handed to ${status.app}. Check the chat to be sure it went." to scheme.onSurfaceVariant
            is ReplyStatus.Failed -> status.why to scheme.error
            null -> null
        }
        if (line != null) Text(line.first, style = MaterialTheme.typography.bodySmall, color = line.second, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
    }
}

internal fun titleFor(item: FeedItemEntity): String = when {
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
