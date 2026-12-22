package dev.landen.env.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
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
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnText
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import dev.landen.env.notifications.model.Section

/** Icon and plain name for each thing you can teach. */
internal fun LearnAction.icon(): ImageVector = when (this) {
    LearnAction.Hide -> Icons.Filled.Close
    LearnAction.Quiet -> EnvIcons.Inbox
    LearnAction.Important -> Icons.Filled.Star
}

internal fun LearnAction.title(): String = when (this) {
    LearnAction.Hide -> "Don't show ones like this"
    LearnAction.Quiet -> "Always quiet"
    LearnAction.Important -> "Always important"
}

internal fun LearnAction.detail(): String = when (this) {
    LearnAction.Hide -> "They skip the Feed. Your phone's own notifications aren't touched."
    LearnAction.Quiet -> "Folded into Noise at the bottom."
    LearnAction.Important -> "Sorted into People, at the top."
}

@Composable
internal fun LearnAction.tint(): Color = when (this) {
    LearnAction.Hide -> MaterialTheme.colorScheme.error
    LearnAction.Quiet -> MaterialTheme.colorScheme.onSurfaceVariant
    LearnAction.Important -> MaterialTheme.colorScheme.primary
}

internal fun LearnScope.label(app: String, sender: String?): String = when (this) {
    LearnScope.Kind -> "This kind"
    LearnScope.Sender -> "From ${sender ?: "this sender"}"
    LearnScope.App -> "All of $app"
}

/**
 * The long-press sheet. Top half teaches the Feed (pick what to do, then what "like this" means,
 * read it back in plain words, save). Bottom half keeps the old row menu: move, to-do, quiet, dismiss.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LearnSheet(
    row: FeedRow,
    learned: List<LearnedRule>,
    onClose: () -> Unit,
    onLearn: (LearnAction, LearnScope, List<String>) -> Unit,
    onForget: (String) -> Unit,
    onOpenLearned: () -> Unit,
    onMove: (Section, Boolean) -> Unit,
    onToggleQuiet: () -> Unit,
    onDismissRow: () -> Unit,
    onAddTodo: () -> Unit,
    scanOff: Boolean = false,
    onToggleScan: (() -> Unit)? = null,
) {
    val item = row.item
    val scheme = MaterialTheme.colorScheme
    val opts = remember(item.id, item.preview, row.quiet) { LearnOptions.forItem(item, row.quiet) }
    var action by remember(item.id) { mutableStateOf<LearnAction?>(null) }
    var scope by remember(item.id) { mutableStateOf(opts.scopes.first()) }
    var words by remember(item.id) { mutableStateOf(opts.keywords.toSet()) }
    val keptWords = opts.keywords.filter { it in words }
    val sorter = remember(item.id, learned) {
        if (!row.teachable) null
        else LearnedRules.firstMatch(learned, item.packageName, item.sender, item.title, listOf(item.title, item.preview).joinToString("\n"))
    }
    var more by remember(item.id) { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        ) {
            // The card you held, so you know what you're teaching about.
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
                Text(
                    "Calls, alarms, sign-in codes and Lock Party always come through, so the Feed doesn't learn from them.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            } else {
                if (sorter != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(RowShape).background(scheme.secondaryContainer).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Sorted by something you taught: ${LearnedRules.describe(sorter)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onForget(sorter.id) }) { Text("Forget") }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text("Teach the Feed", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = scheme.primary)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LearnAction.entries.forEach { a -> ActionTile(a, selected = action == a) { action = a } }
                }

                val picked = action
                AnimatedVisibility(visible = picked != null, enter = fadeIn(), exit = fadeOut()) {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text("Which ones?", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = scheme.primary)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            opts.scopes.forEach { sc ->
                                FilterChip(
                                    selected = scope == sc,
                                    onClick = { scope = sc },
                                    label = { Text(sc.label(item.appLabel, opts.sender), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.heightIn(min = 40.dp),
                                )
                            }
                        }
                        if (scope == LearnScope.Kind) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Matches when the text has all of these words. Tap a word to leave it out.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                opts.keywords.forEach { w ->
                                    val on = w in words
                                    FilterChip(
                                        selected = on,
                                        onClick = { words = if (on) words - w else words + w },
                                        label = { Text(w) },
                                        leadingIcon = if (on) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        val ok = scope != LearnScope.Kind || keptWords.isNotEmpty()
                        val summary = if (!ok) "Keep at least one word, or pick another option above."
                        else LearnedRules.describeTarget(item.appLabel, scope, opts.sender, keptWords) + " " +
                            LearnedRules.describeAction(picked ?: LearnAction.Hide) + "."
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (ok) scheme.onSurface else scheme.error,
                            modifier = Modifier.fillMaxWidth().clip(RowShape).background(scheme.surfaceContainerHigh).padding(14.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { picked?.let { onLearn(it, scope, if (scope == LearnScope.Kind) keptWords else opts.keywords) } },
                            enabled = ok && picked != null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) { Text("Save") }
                        Text(
                            "You can change or undo this any time in Settings → What I've learned.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp).clickable(onClick = onOpenLearned),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(4.dp))
            SheetLine("Add to To-do", onAddTodo)
            if (onToggleScan != null && row.teachable) {
                SheetLine(if (scanOff) "Read this chat for calendar plans again" else "Don't scan this chat for calendar plans", onToggleScan)
            }
            SheetLine(if (row.quiet) "Stop keeping ${item.appLabel} quiet" else "Keep ${item.appLabel} quiet (no preview or reply)", onToggleQuiet)
            SheetLine("Dismiss", onDismissRow)
            SheetLine(if (more) "Hide section choices" else "Move to a section…", { more = !more })
            AnimatedVisibility(visible = more) {
                Column {
                    val who = item.sender ?: item.title
                    Text("Move $who to…", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    SectionPicks { onMove(it, false) }
                    Spacer(Modifier.height(8.dp))
                    Text("Move everything from ${item.appLabel} to…", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    SectionPicks { onMove(it, true) }
                }
            }
        }
    }
}

@Composable
private fun ActionTile(a: LearnAction, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val border = if (selected) scheme.primary else Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RowShape)
            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.45f) else scheme.surfaceContainerHigh)
            .border(2.dp, border, RowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(a.icon(), tint = a.tint())
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onSurface)
            Text(a.detail(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Picked", tint = scheme.primary)
    }
}

@Composable
private fun SheetLine(text: String, onClick: () -> Unit) {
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
fun UndoBar(undo: LearnUndo?, onUndo: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = undo != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        // Keep the last message while sliding out.
        var last by remember { mutableStateOf(undo) }
        if (undo != null) last = undo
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
            Text(last?.message.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = scheme.inverseOnSurface, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            TextButton(onClick = onUndo) { Text("Undo", color = scheme.inversePrimary, fontWeight = FontWeight.SemiBold) }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = scheme.inverseOnSurface) }
        }
    }
}

/** Used by the settings list, so it reads the same as the sheet. */
internal fun ruleWords(r: LearnedRule): String = if (r.keywords.isEmpty()) "" else LearnText.quoteList(r.keywords)
