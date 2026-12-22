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
            Text("Calendar ideas accuracy", style = MaterialTheme.typography.titleMedium)
            ModelAccuracy(container)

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


/**
 * M13: runs the calendar samples through the rules and (if imported) the on-phone model and shows
 * how many come out with the right kind, title and time. The plan's bar is 80%.
 */
@Composable
private fun ModelAccuracy(container: AppContainer) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    val count = remember { dev.landen.env.ideas.CalendarSamples.load(context).size }
    Text(
        "Uses the $count built-in samples. With the model it takes a minute or two.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(
        enabled = !running,
        onClick = {
            running = true
            result = "Running…"
            scope.launch {
                result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val rules = container.ideaSettings().rules
                        val all = dev.landen.env.ideas.CalendarSamples.load(context)
                        val graded = dev.landen.env.ideas.model.Accuracy.graded(all)
                        val byRules = graded.map { dev.landen.env.ideas.RuleExtractor.extract(it.input, rules) }
                        val rulesScore = dev.landen.env.ideas.model.Accuracy.score(graded, byRules, rules)
                        val lines = mutableListOf("Rules: ${rulesScore.right} of ${rulesScore.total} right (${rulesScore.percent}%)")
                        if (container.modelStore.isReady) {
                            val zone = java.time.ZoneId.of(dev.landen.env.ideas.CalendarRules.ZONE)
                            val batch = container.modelClient.run(graded.map { dev.landen.env.ideas.model.ModelPrompt.full(it.input, zone) })
                            if (batch == null) {
                                lines += "Model: didn't start."
                            } else {
                                container.modelStore.record(graded.size, batch.ms, batch.error)
                                val parsed = graded.mapIndexed { i, sample ->
                                    dev.landen.env.ideas.model.ModelPrompt.parse(batch.outputs.getOrNull(i), sample.input, byRules[i])
                                }
                                // Like the phone does: an answer that doesn't parse leaves the rules' guess.
                                val byModel = parsed.mapIndexed { i, e -> e ?: byRules[i] }
                                val m = dev.landen.env.ideas.model.Accuracy.score(graded, byModel, rules)
                                lines += "Model + rules: ${m.right} of ${m.total} right (${m.percent}%), ${"%.1f".format(batch.ms / 1000.0)} s" +
                                    (batch.error?.let { " · problem: $it" } ?: "")
                                lines += "Readable model answers: ${parsed.count { it != null }} of ${parsed.size}" +
                                    (if (parsed.none { it != null }) " (the model ran but didn't answer in the app's format)" else "")
                                if (m.misses.isNotEmpty()) lines += "Model missed: " + m.misses.take(6).joinToString("; ")
                            }
                        } else {
                            lines += "Model: not imported (Setup → AI model)."
                        }
                        if (rulesScore.misses.isNotEmpty()) lines += "Rules missed: " + rulesScore.misses.take(6).joinToString("; ")
                        lines.joinToString("\n")
                    }.getOrElse { "Couldn't run: ${it.javaClass.simpleName}" }
                }
                running = false
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Check accuracy") }
    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
