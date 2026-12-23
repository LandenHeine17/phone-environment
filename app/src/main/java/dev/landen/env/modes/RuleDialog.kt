package dev.landen.env.modes

import android.Manifest
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Edit one rule. Asks for the Android permission that rule type needs, only when you save it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RuleDialog(
    container: AppContainer,
    rule: Rule,
    requestPermissions: (Array<String>) -> Unit,
    canRemove: Boolean,
    onSave: (Rule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var r by remember(rule.id) { mutableStateOf(rule) }
    var hint by remember { mutableStateOf<String?>(null) }
    val sensors = container.modeSensors

    fun neededPermissions(t: RuleType): List<String> = when (t) {
        RuleType.Wifi, RuleType.Location -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        RuleType.Bluetooth -> listOf(Manifest.permission.BLUETOOTH_CONNECT)
        RuleType.Calendar -> listOf(Manifest.permission.READ_CALENDAR)
        RuleType.Time -> emptyList()
    }.filter { !sensors.has(it) }

    fun askIfNeeded(t: RuleType): Boolean {
        val need = neededPermissions(t)
        if (need.isEmpty()) return false
        requestPermissions(need.toTypedArray())
        return true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(r.type.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (r.type) {
                    RuleType.Time -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
                                val d = i + 1
                                FilterChip(selected = d in r.days, onClick = { r = r.copy(days = if (d in r.days) r.days - d else r.days + d) }, label = { Text(label) })
                            }
                        }
                        Text("No days ticked = every day.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("From", modifier = Modifier.width(56.dp))
                            TextButton(onClick = {
                                TimePickerDialog(context, { _, h, m -> r = r.copy(startMinute = h * 60 + m) }, r.startMinute / 60, r.startMinute % 60, false).show()
                            }) { Text(ModeEngine.clock(r.startMinute)) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Until", modifier = Modifier.width(56.dp))
                            TextButton(onClick = {
                                TimePickerDialog(context, { _, h, m -> r = r.copy(endMinute = h * 60 + m) }, (r.endMinute % 1440) / 60, r.endMinute % 60, false).show()
                            }) { Text(ModeEngine.clock(r.endMinute)) }
                        }
                        Text("An end before the start runs past midnight. Same start and end = all day.", style = MaterialTheme.typography.bodySmall)
                    }
                    RuleType.Calendar -> {
                        Text(
                            "This mode turns on while you're in a calendar event whose name contains one of these keywords.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = r.text.orEmpty(),
                            onValueChange = { r = r.copy(text = it) },
                            label = { Text("Calendar keywords") },
                            placeholder = { Text("CSCE, Lecture, Lab") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Example: with \"CSCE, Lecture, Lab\", an event named \"CSCE 156 Lecture\" turns this mode on for as long as it runs. " +
                                "Separate keywords with commas; capital letters don't matter. All-day events don't count. " +
                                "Only the calendars ticked in Settings → Calendar and to-dos are checked (all of them if none are ticked).",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Calendar)) return@TextButton
                            scope.launch {
                                val words = r.text.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                val now = runCatching {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sensors.currentEvents(System.currentTimeMillis()) }
                                }.getOrNull()
                                hint = when {
                                    now == null -> "Couldn't read your calendar just now."
                                    now.isEmpty() -> "You have no timed event happening right now."
                                    else -> {
                                        val hit = now.firstOrNull { (title, _) -> words.isEmpty() || words.any { title.contains(it, ignoreCase = true) } }
                                        if (hit != null) "Yes: \"${hit.first}\" is happening now, so this rule matches."
                                        else "Happening now: " + now.joinToString(", ") { "\"${it.first}\"" } + ". None of them contain these keywords."
                                    }
                                }
                            }
                        }) { Text("Check what's happening now") }
                    }
                    RuleType.Wifi -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Wi-Fi network names") }, modifier = Modifier.fillMaxWidth())
                        Text("Separate with commas. Needs precise location (Android's rule for reading Wi-Fi names).", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Wifi)) return@TextButton
                            scope.launch {
                                val name = runCatching { sensors.wifiName() }.getOrNull()
                                if (name == null) hint = "Couldn't read the current Wi-Fi name. Is Wi-Fi and location on?"
                                else r = r.copy(text = listOfNotNull(r.text?.takeIf { it.isNotBlank() }, name).joinToString(", "))
                            }
                        }) { Text("Add the network I'm on") }
                    }
                    RuleType.Location -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Label (like Library)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (r.lat != null && r.lon != null) "Saved spot: %.4f, %.4f".format(r.lat, r.lon) else "No spot saved yet.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Location)) return@TextButton
                            val here = runCatching { sensors.lastLocation() }.getOrNull()
                            if (here == null) hint = "No recent location. Open Maps for a second, then try again."
                            else r = r.copy(lat = here.first, lon = here.second)
                        }) { Text("Use where I am now") }
                        Text("Within ${r.radiusMeters} m", style = MaterialTheme.typography.bodyMedium)
                        Slider(value = r.radiusMeters.toFloat(), onValueChange = { r = r.copy(radiusMeters = (it / 50).roundToInt() * 50) }, valueRange = 100f..1000f)
                        Text("Uses the phone's last known location while Phone Env is open, so no extra battery use.", style = MaterialTheme.typography.bodySmall)
                    }
                    RuleType.Bluetooth -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Device names") }, modifier = Modifier.fillMaxWidth())
                        Text("Separate with commas. Matches headphones or a car that's connected for audio or calls.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Bluetooth)) return@TextButton
                            scope.launch {
                                val names = runCatching { sensors.bluetoothNames() }.getOrDefault(emptySet())
                                if (names.isEmpty()) hint = "Nothing connected right now."
                                else r = r.copy(text = (ModeEngine.alternatives(r.text) + names).distinct().joinToString(", "))
                            }
                        }) { Text("Add what's connected now") }
                    }
                }
                hint?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                askIfNeeded(r.type)
                onSave(r)
            }) { Text("Keep") }
        },
        dismissButton = {
            Row {
                if (canRemove) TextButton(onClick = onDelete) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
