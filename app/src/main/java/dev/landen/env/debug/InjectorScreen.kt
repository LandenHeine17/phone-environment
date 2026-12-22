package dev.landen.env.debug

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** A saved sample: an anonymized notification as JSON (same shape as the Raw log). */
data class Sample(val name: String, val json: String)

object Samples {
    fun load(context: Context): List<Sample> = runCatching {
        val text = context.assets.open("samples.json").bufferedReader().use { it.readText() }
        parse(text)
    }.getOrDefault(emptyList())

    fun parse(text: String): List<Sample> {
        val arr = JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Sample(o.optString("name", "Sample ${i + 1}"), o.optJSONObject("sample")?.toString() ?: return@mapNotNull null)
        }
    }
}

/**
 * Feeds samples through the real parser as if they came from a chosen app. Injected rows are
 * marked as samples (no reply) and "Clear samples" removes them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InjectorScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val samples = remember { Samples.load(context) }
    val scope = rememberCoroutineScope()
    var asPackage by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    fun inject(json: String, name: String) {
        scope.launch {
            status = withContext(Dispatchers.IO) {
                runCatching {
                    val now = System.currentTimeMillis()
                    var c: Captured = CapturedJson.decode(json, fallbackTime = now)
                    asPackage?.let { pkg -> c = c.copy(packageName = pkg, appLabel = container.extractor.label(pkg)) }
                    if (c.appLabel == null) c = c.copy(appLabel = container.extractor.label(c.packageName))
                    c = c.copy(key = "sample|${c.packageName}|$now")
                    val r = container.feedRepository.ingest(c, source = "sample")
                    when {
                        r.captured == null -> "$name: denylisted app, nothing stored"
                        r.threadKey == null -> "$name: saved to the Raw log only (summary/ongoing)"
                        else -> "Injected: $name"
                    }
                }.getOrElse { "Couldn't inject $name: ${it.javaClass.simpleName}" }
            }
        }
    }

    SubScreen("Sample injector", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("As if from:", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val choices = listOf(
                    null to "The sample's app",
                    "com.microsoft.office.outlook" to "Outlook",
                    "com.groupme.android" to "GroupMe",
                    "com.snapchat.android" to "Snapchat",
                    "com.instagram.android" to "Instagram",
                    "com.samsung.android.messaging" to "Messages",
                    "com.google.android.gm" to "Gmail",
                    "com.instructure.candroid" to "Canvas",
                    "com.android.shell" to "Shell",
                )
                choices.forEach { (pkg, label) ->
                    FilterChip(selected = asPackage == pkg, onClick = { asPackage = pkg }, label = { Text(label) })
                }
            }
            if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { samples.forEach { inject(it.json, it.name) }; status = "Injected all ${samples.size}" }) { Text("Inject all") }
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { container.feedRepository.clearSamples() } }
                        status = "Samples cleared"
                    }
                }) { Text("Clear samples") }
            }
            // M12: calendar samples go straight into the calendar pipeline (not the Feed) and land in Review.
            Text("Calendar ideas", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    scope.launch {
                        status = withContext(Dispatchers.IO) {
                            val list = dev.landen.env.ideas.CalendarSamples.load(context)
                            val results = list.map { s -> runCatching { container.ideas.consider(s.input) }.getOrNull() }
                            val byStatus = results.groupingBy { it?.status ?: "nothing found" }.eachCount()
                            "Ran ${list.size} calendar samples: " + byStatus.entries.joinToString(", ") { "${it.value} ${it.key}" }
                        }
                    }
                }) { Text("Calendar samples") }
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { container.ideas.clearSamples() } }
                        status = "Calendar samples cleared"
                    }
                }) { Text("Clear them") }
            }
            samples.forEach { s ->
                OutlinedButton(onClick = { inject(s.json, s.name) }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(s.name)
                }
            }
            Text("Paste a sample (JSON, e.g. from Raw log → Copy as sample):", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
            OutlinedTextField(value = custom, onValueChange = { custom = it }, modifier = Modifier.fillMaxWidth(), minLines = 4)
            Button(onClick = { inject(custom, "pasted sample") }, enabled = custom.isNotBlank(), modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Inject pasted sample")
            }
        }
    }
}
