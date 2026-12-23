package dev.landen.env.feed

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.landen.env.R
import dev.landen.env.cards.MusicController
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.IconBadge
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.home.AppIcon
import dev.landen.env.notifications.model.Running
import dev.landen.env.notifications.model.RunningKind
import dev.landen.env.core.ui.overPicture

/**
 * What's running right now, at the very top of the Feed: music with its buttons, directions with the
 * next turn, and a small button for everything else (Tailscale, Wispr Flow). Tap opens it, hold for its menu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunningSection(
    running: List<RunningRow>,
    music: MusicController.NowPlaying?,
    actions: FeedActions,
    onMenu: (RunningRow) -> Unit,
) {
    val player = music?.let { np -> running.firstOrNull { it.note.packageName == np.packageName && it.note.kind == RunningKind.Music } }
    // The player already stands for its own notification.
    val rest = running.filter { it.note.key != player?.note?.key }
    Column(Modifier.fillMaxWidth()) {
        SectionLabel("Running")
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            music?.let { np -> MusicLine(np, brief = player?.brief == true, actions = actions, onMenu = player?.let { p -> { onMenu(p) } }) }
            rest.filter { it.note.wide && !it.brief }.forEach { row -> WideLine(row, onOpen = { actions.onOpenRunning(row) }, onMenu = { onMenu(row) }) }
            val small = rest.filterNot { it.note.wide && !it.brief }
            if (small.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    small.forEach { row -> SmallButton(row, onOpen = { actions.onOpenRunning(row) }, onMenu = { onMenu(row) }) }
                }
            }
        }
    }
}

@Composable
private fun RowIcon(row: RunningRow, size: Dp) {
    val key = row.iconKey
    if (key != null) AppIcon(key, size) else IconBadge(EnvIcons.Bolt, size = size.value.toInt())
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmallButton(row: RunningRow, onOpen: () -> Unit, onMenu: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh.overPicture())
            .combinedClickable(onClick = onOpen, onLongClick = onMenu, onLongClickLabel = "Options")
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(row, 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(row.note.appLabel, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
    }
}

@Composable
private fun WideLine(row: RunningRow, onOpen: () -> Unit, onMenu: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    EnvCard(onClick = onOpen, onLongClick = onMenu, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(row, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(row.note.title.ifEmpty { row.note.appLabel }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (row.note.text.isNotEmpty()) {
                    Text(row.note.text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MusicLine(np: MusicController.NowPlaying, brief: Boolean, actions: FeedActions, onMenu: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    EnvCard(onClick = actions.onOpenMusic, onLongClick = onMenu, contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (np.art != null && !brief) {
                Image(np.art, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(if (brief) "Music" else np.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!brief) np.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            MusicButton(R.drawable.ic_previous, "Previous", actions.onPreviousSong)
            MusicButton(if (np.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, if (np.isPlaying) "Pause" else "Play", actions.onPlayPause)
            MusicButton(R.drawable.ic_next, "Next", actions.onNextSong)
        }
    }
}

@Composable
private fun MusicButton(icon: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
    }
}

/** Hold something in the Running row. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RunningSheet(
    row: RunningRow,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onAction: (Int) -> Unit,
    onSetHidden: (Boolean) -> Unit,
    onHideHere: () -> Unit,
    onNotPersistent: () -> Unit,
) {
    val n = row.note
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                RowIcon(row, 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(n.appLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val says = if (row.brief) "" else listOf(n.title, n.text).filter { it.isNotEmpty() && !it.equals(n.appLabel, ignoreCase = true) }.joinToString(" · ")
                    Text(says.ifEmpty { "Running" }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (row.chips.isNotEmpty()) {
                FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.chips.forEach { chip -> AssistChip(onClick = { onAction(chip.index) }, label = { Text(chip.title) }, modifier = Modifier.heightIn(min = 44.dp)) }
                }
            }
            Spacer(Modifier.size(16.dp))
            RowGroup {
                SwitchRow(
                    "Hide from Samsung's bar",
                    checked = row.hidden,
                    onCheckedChange = onSetHidden,
                    subtitle = n.stuck ?: Running.hideCost(n.kind),
                    enabled = n.stuck == null,
                )
            }
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
                SheetLine("Open ${n.appLabel}", onOpen)
                if (row.markedBy != null) SheetLine("Not persistent, show it as a card", onNotPersistent)
                else if (!n.fixed) SheetLine("Don't show it in Running", onHideHere)
            }
        }
    }
}
