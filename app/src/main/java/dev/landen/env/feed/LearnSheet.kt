package dev.landen.env.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.IconBadge
import dev.landen.env.core.ui.RowShape
import dev.landen.env.home.AppIcon
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnChoice
import dev.landen.env.notifications.model.LearnChoices
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import dev.landen.env.notifications.model.Section

/** Icon and plain name for each thing you can teach. */
internal fun LearnAction.icon(): ImageVector = when (this) {
    LearnAction.Hide -> Icons.Filled.Close
    LearnAction.Quiet -> EnvIcons.Inbox
    LearnAction.Important -> Icons.Filled.Star
    LearnAction.Persistent -> EnvIcons.Bolt
}

internal fun LearnAction.title(): String = when (this) {
    LearnAction.Hide -> "Hide"
    LearnAction.Quiet -> "Quiet"
    LearnAction.Important -> "Important"
    LearnAction.Persistent -> "Persistent"
}

internal fun LearnAction.detail(): String = when (this) {
    LearnAction.Hide -> "Never in the Feed. Samsung's bar still shows them"
    LearnAction.Quiet -> "Folded into Noise at the bottom"
    LearnAction.Important -> "In People, at the top"
    LearnAction.Persistent -> "In Running, not with your cards. Leaves Samsung's bar too, except maps and music"
}

@Composable
internal fun LearnAction.tint(): Color = when (this) {
    LearnAction.Hide -> MaterialTheme.colorScheme.error
    LearnAction.Quiet -> MaterialTheme.colorScheme.onSurfaceVariant
    LearnAction.Important, LearnAction.Persistent -> MaterialTheme.colorScheme.primary
}

internal fun LearnScope.label(app: String, sender: String?): String = when (this) {
    LearnScope.Kind -> "This kind"
    LearnScope.Sender -> "From ${sender ?: "this sender"}"
    LearnScope.App -> "All of $app"
    LearnScope.Status -> "Every status note"
    LearnScope.Ongoing -> "While it's running"
}

/**
 * The hold menu. Pick what to do, then which ones: each line says in plain words what it would catch,
 * and tapping it does it (with Undo). Below that, things for this one card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnSheet(
    row: FeedRow,
    learned: List<LearnedRule>,
    onClose: () -> Unit,
    onLearn: (LearnAction, LearnChoice) -> Unit,
    onForget: (String) -> Unit,
    onOpenLearned: () -> Unit,
    onMove: (Section, Boolean) -> Unit,
    onToggleQuiet: () -> Unit,
    onDismissRow: () -> Unit,
    onAddTodo: () -> Unit,
    scanOff: Boolean = false,
    onToggleScan: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LearnMenu(row, learned, onLearn, onForget, onOpenLearned, onMove, onToggleQuiet, onDismissRow, onAddTodo, scanOff, onToggleScan)
    }
}

/** What's inside the sheet, on its own so it can be tested. */
@Composable
internal fun LearnMenu(
    row: FeedRow,
    learned: List<LearnedRule>,
    onLearn: (LearnAction, LearnChoice) -> Unit,
    onForget: (String) -> Unit = {},
    onOpenLearned: () -> Unit = {},
    onMove: (Section, Boolean) -> Unit = { _, _ -> },
    onToggleQuiet: () -> Unit = {},
    onDismissRow: () -> Unit = {},
    onAddTodo: () -> Unit = {},
    scanOff: Boolean = false,
    onToggleScan: (() -> Unit)? = null,
) {
    val item = row.item
    val scheme = MaterialTheme.colorScheme
    val card = remember(item, row.quiet) { item.toLearnCard(row.quiet) }
    val choices = remember(card) { LearnChoices.forCard(card) }
    var action by remember(item.id) { mutableStateOf<LearnAction?>(null) }
    val sorter = remember(card, learned) { if (row.teachable) LearnedRules.firstMatch(learned, LearnChoices.subject(card)) else null }
    var more by remember(item.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
        // The card you held, so you know what this is about.
        Row(verticalAlignment = Alignment.CenterVertically) {
            val key = row.iconKey
            if (key != null) AppIcon(key, 40.dp) else IconBadge(EnvIcons.Inbox)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(titleFor(item), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (row.quiet) "${item.appLabel} (quiet app)" else item.preview.ifBlank { item.appLabel },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        if (!row.teachable) {
            Text("Calls, alarms, sign-in codes and Lock Party always show, so there's nothing to teach here.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        } else {
            if (sorter != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RowShape).background(scheme.secondaryContainer).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("You taught this: ${LearnedRules.describe(sorter)}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onForget(sorter.id) }) { Text("Forget") }
                }
                Spacer(Modifier.height(12.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LearnChoices.actions(card).forEach { a -> Teach(a, open = action == a, choices = choices, onToggle = { action = if (action == a) null else a }) { onLearn(a, it) } }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
        Spacer(Modifier.height(4.dp))
        SheetLine("Clear just this one", onDismissRow)
        SheetLine("Add to To-do", onAddTodo)
        SheetLine(if (more) "Less" else "More…", { more = !more })
        AnimatedVisibility(visible = more) {
            Column {
                // A chat can turn out to be something that's always on; the narrowest choice is the one meant.
                if (row.teachable && LearnAction.Persistent !in LearnChoices.actions(card)) {
                    choices.firstOrNull()?.let { ch -> SheetLine("It's not a message, it's persistent") { onLearn(LearnAction.Persistent, ch) } }
                }
                if (onToggleScan != null && row.teachable && item.isConversation) {
                    SheetLine(if (scanOff) "Read this chat for suggestions again" else "Don't read this chat for suggestions", onToggleScan)
                }
                SheetLine(if (row.quiet) "Show ${item.appLabel}'s previews and replies again" else "Never show ${item.appLabel}'s previews or replies", onToggleQuiet)
                val who = if (item.isGroup) item.title else item.sender ?: item.title
                if (item.isConversation) {
                    Text("Move $who to", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    SectionPicks { onMove(it, false) }
                }
                Text("Move everything from ${item.appLabel} to", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                SectionPicks { onMove(it, true) }
                SheetLine("See everything I've learned", onOpenLearned)
            }
        }
    }
}

/** "Hide", and under it which ones. */
@Composable
private fun Teach(a: LearnAction, open: Boolean, choices: List<LearnChoice>, onToggle: () -> Unit, onPick: (LearnChoice) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RowShape).background(scheme.surfaceContainerHigh)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(a.icon(), tint = a.tint())
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(a.title(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                Text(a.detail(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = if (open) "Close" else "Choose which", tint = scheme.onSurfaceVariant)
        }
        AnimatedVisibility(visible = open) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.forEach { ch ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHighest).clickable { onPick(ch) }
                            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(ch.title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                        Text(ch.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SheetLine(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 13.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionPicks(onPick: (Section) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Section.entries.forEach { s -> FilterChip(selected = false, onClick = { onPick(s) }, label = { Text(s.title) }) }
    }
}

/** Shown at the bottom of the Feed for a few seconds after you teach it something. */
@Composable
fun UndoBar(undo: LearnUndo?, onUndo: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) = MessageBar(undo?.message, onUndo, onClose, modifier)

/** One line at the bottom about what just happened, with Undo when there's something to undo. */
@Composable
fun MessageBar(message: String?, onUndo: (() -> Unit)?, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = message != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        // Keep the last message while sliding out.
        var last by remember { mutableStateOf(message) }
        if (message != null) last = message
        Row(
            Modifier
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.inverseSurface)
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(last.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = scheme.inverseOnSurface, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            if (onUndo != null) TextButton(onClick = onUndo) { Text("Undo", color = scheme.inversePrimary, fontWeight = FontWeight.SemiBold) }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = scheme.inverseOnSurface) }
        }
    }
}
