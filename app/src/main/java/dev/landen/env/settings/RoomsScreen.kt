package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.plane.Room
import dev.landen.env.plane.RoomLayout

/**
 * Settings → Rooms: which optional rooms float on the map. Each new one lands in the free spot
 * nearest Home; pinch to zoom out and hold a bubble to move it anywhere.
 */
@Composable
fun RoomsScreen(container: AppContainer, onBack: () -> Unit) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val layout = RoomLayout.decode(settings.roomLayout)
    fun save(next: RoomLayout) = container.settings.update { it.copy(roomLayout = next.encode()) }
    EnvPanel(title = "Rooms", subtitle = "${layout.rooms.size} on your map", onBack = onBack) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(
                "Pinch anywhere to zoom out, then hold a bubble and drag it to move that room. Home stays in the middle.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 8.dp),
            )
            SectionLabel("Extra rooms")
            RowGroup {
                val extras = Room.entries.filter { it.optional }
                extras.forEachIndexed { i, room ->
                    if (i > 0) GroupDivider()
                    SwitchRow(
                        room.title,
                        checked = layout.has(room),
                        onCheckedChange = { on -> (if (on) layout.show(room) else layout.hide(room))?.let(::save) },
                        subtitle = describe(room),
                        icon = icon(room),
                    )
                }
            }
            SectionLabel("Always there")
            Text(
                Room.entries.filter { !it.optional }.joinToString(", ") { it.title } + ". You can move these, not remove them.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPad),
            )
            if (layout != RoomLayout.DEFAULT) {
                TextButton(onClick = { save(RoomLayout.DEFAULT) }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("Put every room back where it started")
                }
            }
        }
    }
}

private fun describe(room: Room): String = when (room) {
    Room.Calendar -> "Your next 7 days from every calendar"
    Room.Notes -> "One page of notes that saves as you type"
    Room.Music -> "What's playing, big, with the controls"
    Room.Weather -> "Now, today's high and low"
    Room.Apps -> "Your apps in a grid like a normal home screen, plus widgets you can size"
    else -> ""
}

private fun icon(room: Room): ImageVector = when (room) {
    Room.Calendar -> Icons.Filled.DateRange
    Room.Notes -> Icons.Filled.Edit
    Room.Music -> Icons.Filled.PlayArrow
    Room.Apps -> Icons.Filled.Home
    else -> Icons.Filled.Star
}
