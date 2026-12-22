package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.BuildConfig
import dev.landen.env.Screen
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.update.UpdateState
import dev.landen.env.update.settingsText

/**
 * The gear at the top right of Home opens this (long-press on empty space too, or type
 * "settings" in search). Version and updates first, then everything else in groups.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    updateState: UpdateState,
    settings: EnvSettings,
    onChangeSettings: ((EnvSettings) -> EnvSettings) -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpen: (Screen) -> Unit,
    onSwitchHomeApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            val variant = if (BuildConfig.DEBUG) "dev build" else "stable build"
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text("Phone Env", style = MaterialTheme.typography.headlineSmall)
                Text("Version ${BuildConfig.VERSION_NAME} · $variant", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                if (updateState is UpdateState.Available) {
                    Button(onClick = onInstallUpdate, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Install update") }
                } else {
                    Button(onClick = onCheckForUpdates, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Check for updates") }
                }
                val status = updateState.settingsText()
                if (status.isNotEmpty()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }

            SectionLabel("Your phone")
            RowGroup {
                SettingRow("Modes", subtitle = "What Home shows and when", icon = EnvIcons.Palette, onClick = { onOpen(Screen.Modes) })
                GroupDivider()
                SettingRow("To-do", icon = Icons.Filled.Check, onClick = { onOpen(Screen.Todo) })
                GroupDivider()
                SettingRow("Feed", subtitle = "Sections, quiet apps, quick replies", icon = Icons.Filled.Notifications, onClick = { onOpen(Screen.FeedSettings) })
                GroupDivider()
                SettingRow("What I've learned", subtitle = "What the Feed hides, quiets or keeps on top", icon = EnvIcons.Inbox, onClick = { onOpen(Screen.Learned) })
                GroupDivider()
                SettingRow("Home cards", subtitle = "Weather, calendar, music", icon = Icons.Filled.Star, onClick = { onOpen(Screen.CardSettings) })
                GroupDivider()
                SettingRow("Rooms", subtitle = "Add Calendar, Notes, Music or Weather; pinch out to move rooms", icon = Icons.Filled.Home, onClick = { onOpen(Screen.Rooms) })
                GroupDivider()
                SettingRow("Calendar ideas", subtitle = "Plans from messages, Review, which apps are read", icon = Icons.Filled.DateRange, onClick = { onOpen(Screen.CalendarIdeas) })
            }

            SectionLabel("Look and feel")
            RowGroup {
                SwitchRow(
                    "Color everything by mode",
                    checked = settings.modeTint,
                    onCheckedChange = { on -> onChangeSettings { it.copy(modeTint = on) } },
                    subtitle = "Buttons and highlights take the current mode's color",
                    icon = EnvIcons.Palette,
                )
                GroupDivider()
                SwitchRow(
                    "Haptics",
                    checked = settings.haptics,
                    onCheckedChange = { on -> onChangeSettings { it.copy(haptics = on) } },
                    subtitle = "Small vibrations for swipes and confirmations",
                    icon = EnvIcons.Bolt,
                )
            }

            SectionLabel("Setup and extras")
            RowGroup {
                SettingRow("Setup", subtitle = "Permissions, Feed handle, Gmail, Shizuku, Private Space", icon = Icons.Filled.Settings, onClick = { onOpen(Screen.Setup) })
                GroupDivider()
                SettingRow("Send feedback", subtitle = "Or swipe left on Home", icon = EnvIcons.Feedback, onClick = { onOpen(Screen.Feedback) })
                GroupDivider()
                SettingRow("Back up and restore", icon = Icons.Filled.Refresh, onClick = { onOpen(Screen.Backup) })
                GroupDivider()
                SettingRow("Developer", subtitle = "Samples, problem log, tests", icon = Icons.Filled.Info, onClick = { onOpen(Screen.Developer) })
            }

            SectionLabel("Escape hatch")
            RowGroup {
                SettingRow("Switch Home app", subtitle = "Go back to One UI Home", icon = Icons.Filled.Home, iconTint = MaterialTheme.colorScheme.error, onClick = onSwitchHomeApp)
            }

            Text(
                "Drag any way to float to the next room · Pinch to see every room and hold one to move it · Tap the mode chip to switch modes",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }
}
