package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.BuildConfig
import dev.landen.env.Screen
import dev.landen.env.update.UpdateState
import dev.landen.env.update.settingsText

/**
 * The gear at the top right of Home opens this (long-press on empty space too, or type
 * "settings" in search). Version, updates, modes, to-do, setup, Feed and card settings, backup,
 * developer tools, and the escape hatch back to One UI Home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    updateState: UpdateState,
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
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            val variant = if (BuildConfig.DEBUG) "dev build" else "stable build"
            Text("Phone Env", style = MaterialTheme.typography.headlineSmall)
            Text("Version ${BuildConfig.VERSION_NAME} · $variant", style = MaterialTheme.typography.bodyMedium)

            Spacer(Modifier.height(24.dp))
            if (updateState is UpdateState.Available) {
                Button(onClick = onInstallUpdate, modifier = Modifier.fillMaxWidth()) { Text("Install update") }
            } else {
                Button(onClick = onCheckForUpdates, modifier = Modifier.fillMaxWidth()) { Text("Check for updates") }
            }
            val status = updateState.settingsText()
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(status, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { onOpen(Screen.Modes) }, modifier = Modifier.fillMaxWidth()) { Text("Modes") }
            OutlinedButton(onClick = { onOpen(Screen.Todo) }, modifier = Modifier.fillMaxWidth()) { Text("To-do") }
            OutlinedButton(onClick = { onOpen(Screen.Setup) }, modifier = Modifier.fillMaxWidth()) { Text("Setup checklist") }
            OutlinedButton(onClick = { onOpen(Screen.FeedSettings) }, modifier = Modifier.fillMaxWidth()) { Text("Feed settings") }
            OutlinedButton(onClick = { onOpen(Screen.CardSettings) }, modifier = Modifier.fillMaxWidth()) { Text("Home cards") }
            OutlinedButton(onClick = { onOpen(Screen.Backup) }, modifier = Modifier.fillMaxWidth()) { Text("Back up and restore") }
            OutlinedButton(onClick = { onOpen(Screen.Developer) }, modifier = Modifier.fillMaxWidth()) { Text("Developer (samples, problem log, tests)") }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onSwitchHomeApp, modifier = Modifier.fillMaxWidth()) {
                Text("Switch Home app (back to One UI Home)")
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "Swipe up: search · Swipe down: Feed · Swipe right: To-do · Tap the mode name under the clock to switch modes",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
