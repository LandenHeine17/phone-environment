package dev.landen.env.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.notifications.model.Denylist
import dev.landen.env.notifications.model.TakeoverPolicy

/** Feed settings: previews, take over the shade (per app, opt-in), quiet apps, never-read list. */
@Composable
fun FeedSettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val s by container.settings.state.collectAsStateWithLifecycle()
    val apps by container.apps.apps.collectAsStateWithLifecycle()
    val hits by container.learnedStats.hits.collectAsStateWithLifecycle()
    val lockParty = container.lockPartyPackage()
    val appChoices = remember(apps) { apps.filter { !it.isWorkProfile }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() } }
    var showTakeoverApps by remember { mutableStateOf(false) }
    var showQuietApps by remember { mutableStateOf(false) }
    var newDeny by remember { mutableStateOf("") }
    var lpField by remember { mutableStateOf(s.lockPartyPackage ?: "") }

    SubScreen("Feed settings", onBack) {
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            item {
                ToggleRow("Hide previews", "Rows show only the app and sender until you tap.", s.hidePreviews) { v ->
                    container.settings.update { it.copy(hidePreviews = v) }
                }
                val promoHits = hits[dev.landen.env.notifications.model.Pipeline.PROMO_RULE]?.count ?: 0
                ToggleRow(
                    "Hide ads and promotions",
                    "Deals, points and reward nudges, store newsletters: kept out of the Feed. Off: they fold into Noise instead. " +
                        "Either way they never become to-dos or calendar ideas, and texts from people are never touched. " +
                        "If one slips through, long-press it and pick Don't show." +
                        if (promoHits > 0) " Kept out so far: $promoHits." else "",
                    s.hidePromos,
                ) { v -> container.settings.update { it.copy(hidePromos = v) } }
                ToggleRow(
                    "Stay in sync with Samsung's panel",
                    "Handled in Samsung's panel or the app: the card leaves the Feed. Swiped away, opened or cleared in the Feed: " +
                        "the notification leaves Samsung's panel (never calls, alarms, Lock Party).",
                    s.shadeSync,
                ) { v -> container.settings.update { it.copy(shadeSync = v) } }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    "Take over the shade",
                    "For the apps you pick below, clear the original right after it's saved to the Feed. " +
                        "Never for calls, alarms, emergency alerts, codes, system apps or Lock Party. Turns itself off if the app crashes or loses access.",
                    s.takeoverEnabled,
                ) { v -> container.settings.update { it.copy(takeoverEnabled = v, takeoverOffReason = null) } }
                ToggleRow(
                    "Every app (hide everything from Samsung's panel)",
                    "Instead of only the apps you pick. Your lock screen will show almost nothing, and the sound and pop-up still happen first.",
                    s.takeoverAllApps,
                ) { v -> container.settings.update { it.copy(takeoverAllApps = v, takeoverEnabled = if (v) true else it.takeoverEnabled, takeoverOffReason = if (v) null else it.takeoverOffReason) } }
                Text(if (s.takeoverAllApps) "Takeover apps: every app" else "Takeover apps: ${s.takeoverApps.size} picked", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { showTakeoverApps = !showTakeoverApps }) { Text(if (showTakeoverApps) "Hide app list" else "Pick apps") }
            }
            if (showTakeoverApps) {
                items(appChoices, key = { "t" + it.packageName }) { app ->
                    val blocked = TakeoverPolicy.blockedReason(app.packageName, lockParty, context.packageName)
                    CheckRow(app.label, blocked, checked = app.packageName in s.takeoverApps, enabled = blocked == null) { v ->
                        container.settings.update { it.copy(takeoverApps = if (v) it.takeoverApps + app.packageName else it.takeoverApps - app.packageName) }
                    }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Quiet apps", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Rows from these apps stay collapsed: no preview, no reply box, no buttons. Open goes through the normal launcher, " +
                        "so an app blocker still gets its say. Empty by default (your call).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { showQuietApps = !showQuietApps }) { Text(if (showQuietApps) "Hide app list" else "Pick apps (${s.quietApps.size})") }
            }
            if (showQuietApps) {
                items(appChoices, key = { "q" + it.packageName }) { app ->
                    CheckRow(app.label, null, checked = app.packageName in s.quietApps, enabled = true) { v ->
                        container.settings.update { it.copy(quietApps = if (v) it.quietApps + app.packageName else it.quietApps - app.packageName) }
                    }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Never read", style = MaterialTheme.typography.titleMedium)
                Text("Notifications from these packages are dropped before anything is saved.", style = MaterialTheme.typography.bodyMedium)
                s.denylist.sorted().forEach { pkg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(labelFor(appChoices, pkg), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { container.settings.update { it.copy(denylist = it.denylist - pkg) } }) { Text("Remove") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newDeny, { newDeny = it.trim() }, Modifier.weight(1f), label = { Text("Package name") }, singleLine = true)
                    TextButton(enabled = newDeny.contains('.'), onClick = {
                        val p = newDeny
                        container.settings.update { it.copy(denylist = it.denylist + p) }
                        newDeny = ""
                    }) { Text("Add") }
                }
                TextButton(onClick = { container.settings.update { it.copy(denylist = Denylist.DEFAULT) } }) { Text("Reset to defaults") }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Lock Party", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (lockParty != null) "Found: ${labelFor(appChoices, lockParty)} ($lockParty). Its notifications pass through untouched and are never cleared."
                    else "Not found by name. If it's installed, type its package name so it's never touched.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(lpField, { lpField = it.trim() }, Modifier.weight(1f), label = { Text("Package (optional)") }, singleLine = true)
                    TextButton(onClick = { container.settings.update { it.copy(lockPartyPackage = lpField.ifBlank { null }) } }) { Text("Save") }
                }
                if (s.userRules.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Your section rules", style = MaterialTheme.typography.titleMedium)
                    s.userRules.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${r.packageName?.let { p -> labelFor(appChoices, p) } ?: "Any app"}${r.sender?.let { " · $it" } ?: ""} → ${r.section.title}", Modifier.weight(1f))
                            TextButton(onClick = { container.settings.update { it.copy(userRules = it.userRules - r) } }) { Text("Remove") }
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

private fun labelFor(apps: List<dev.landen.env.home.AppEntry>, pkg: String): String =
    apps.firstOrNull { it.packageName == pkg }?.label ?: pkg

@Composable
internal fun ToggleRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CheckRow(title: String, note: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Checkbox(checked = checked && enabled, onCheckedChange = if (enabled) onChange else null, enabled = enabled)
    }
}

@Composable
internal fun SmallButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.padding(end = 8.dp, top = 4.dp)) { Text(text) }
}
