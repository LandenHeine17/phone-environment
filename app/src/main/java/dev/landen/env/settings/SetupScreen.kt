package dev.landen.env.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen

/** Everything the phone needs to allow, with a button for each. Re-checks when you come back. */
@Composable
fun SetupScreen(container: AppContainer, onBack: () -> Unit, onOpenCardSettings: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val homeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    @Suppress("UNUSED_EXPRESSION") tick // re-read everything below on each tick
    val isHome = SystemChecks.isDefaultHome(context)
    val access = SystemChecks.hasNotificationAccess(context)
    val battery = SystemChecks.isIgnoringBatteryOptimizations(context)
    val calendar = container.calendar.hasPermission()
    val weather = container.weather.isConfigured()

    SubScreen("Setup", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Item(
                done = isHome,
                title = "Default Home app",
                body = "Needed so the Home button and swipe-up-to-go-home land here instead of One UI Home.",
                button = "Set as default",
            ) {
                val req = SystemChecks.requestDefaultHomeIntent(context)
                if (req != null) runCatching { homeLauncher.launch(req) }.onFailure { context.startSafely(SystemChecks.homeSettingsIntent()) }
                else context.startSafely(SystemChecks.homeSettingsIntent())
            }
            Item(
                done = access,
                title = "Notification access",
                body = "Lets the Feed read notifications. Nothing leaves the phone. If the switch is greyed out " +
                    "(\"Restricted setting\"), tap App info, then ⋮ (top right) → Allow restricted settings, then try again.",
                button = "Open notification access",
                secondButton = "App info",
                onSecond = { context.startSafely(SystemChecks.appInfoIntent(context)) },
            ) { context.startSafely(SystemChecks.notificationAccessIntent(context), SystemChecks.notificationAccessListIntent()) }
            Item(
                done = battery,
                title = "Battery: don't put this app to sleep",
                body = "Samsung kills background apps. Allow this, then also: Settings → Battery → Background usage limits → " +
                    "Never sleeping apps → add this app, and turn off \"Put unused apps to sleep\".",
                button = "Allow",
            ) { context.startSafely(SystemChecks.batteryExemptionIntent(context), SystemChecks.appInfoIntent(context)) }
            Item(
                done = calendar,
                title = "Calendar (Now card)",
                body = "Reads your calendars to show what's next on Home. Pick which calendars in Home cards settings.",
                button = "Allow calendar",
            ) { permLauncher.launch(Manifest.permission.READ_CALENDAR) }
            Item(
                done = weather,
                title = "Weather location",
                body = "Use your rough location, or type a city instead in Home cards settings.",
                button = "Allow rough location",
                secondButton = "Type a city",
                onSecond = onOpenCardSettings,
            ) { permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Item(
    done: Boolean,
    title: String,
    body: String,
    button: String,
    secondButton: String? = null,
    onSecond: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (done) "✓ " else "○ ", style = MaterialTheme.typography.titleMedium, color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 8.dp)) {
            if (!done) Button(onClick = onClick) { Text(button) } else OutlinedButton(onClick = onClick) { Text(button) }
            if (secondButton != null) {
                Spacer(Modifier.padding(4.dp))
                OutlinedButton(onClick = onSecond) { Text(secondButton) }
            }
        }
    }
}
