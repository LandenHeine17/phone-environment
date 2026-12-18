package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import kotlinx.coroutines.launch

/**
 * Raw log, sample injector, the problem log, failure test switches and "delete everything".
 * Find it from the gear on Home (top right) → Developer.
 */
@Composable
fun DeveloperScreen(container: AppContainer, onBack: () -> Unit, onOpenRawLog: () -> Unit, onOpenInjector: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val h = container.health
    val problems by container.problems.entries.collectAsStateWithLifecycle()
    val brokenDb by container.devFlags.simulateDbFailureFlow.collectAsStateWithLifecycle()
    val safeMode by container.safeMode.on.collectAsStateWithLifecycle()

    fun run(done: String, block: suspend () -> Unit) {
        scope.launch {
            status = runCatching { block() }.fold({ done }, { "Couldn't do that: ${it.javaClass.simpleName}" })
        }
    }

    SubScreen("Developer", onBack) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(
                "Listener: " + if (h.isConnected) "connected" else "not connected",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Last notification seen: " + if (h.lastPost == 0L) "never" else feedTime(h.lastPost), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onOpenRawLog, modifier = Modifier.fillMaxWidth()) { Text("Raw notification log") }
            OutlinedButton(onClick = onOpenInjector, modifier = Modifier.fillMaxWidth()) { Text("Inject sample notifications") }
            OutlinedButton(onClick = { run("Samples cleared") { container.feedRepository.clearSamples() } }, modifier = Modifier.fillMaxWidth()) {
                Text("Clear samples from the Feed")
            }

            Spacer(Modifier.height(24.dp))
            Text("Failure tests", style = MaterialTheme.typography.titleMedium)
            SwitchRow(
                "Pretend the database is broken",
                "Home should still open with your apps. The Feed and To-do show a message instead.",
                brokenDb,
            ) { on ->
                container.devFlags.simulateDbFailure = on
                if (!on) container.dbHolder.clearUnavailable()
            }
            SwitchRow(
                "Safe mode",
                "Turns on by itself after 3 crashes in 2 minutes: plain Home, no cards, Feed paused.",
                safeMode,
            ) { on ->
                container.safeMode.set(on)
                container.modes.refreshSoon()
            }

            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Problem log", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (problems.isNotEmpty()) TextButton(onClick = { container.problems.clear() }) { Text("Clear") }
            }
            Text(
                "Errors the app caught and kept going. Only error types and code lines, never notification text.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (problems.isEmpty()) {
                Text("Nothing logged.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
            problems.forEach { p ->
                Column(Modifier.padding(top = 8.dp)) {
                    Text("${feedTime(p.time)} · ${p.area}", style = MaterialTheme.typography.labelMedium)
                    Text(p.what, style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete all saved notifications") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete everything?") },
            text = { Text("Clears the Feed, the dismissed list and the raw log. Your settings, modes and to-dos stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    run("Deleted") { container.feedRepository.purgeAll() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.padding(start = 12.dp))
    }
}

private fun feedTime(millis: Long): String = dev.landen.env.feed.shortTime(millis, System.currentTimeMillis())
