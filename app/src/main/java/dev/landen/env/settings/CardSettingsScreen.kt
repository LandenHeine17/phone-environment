package dev.landen.env.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.cards.CalendarSource
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Home cards: which calendars feed the Now card, where the weather is for, °F or °C. */
@Composable
fun CardSettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val s by container.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var calendars by remember { mutableStateOf<List<CalendarSource.CalendarInfo>>(emptyList()) }
    var city by remember { mutableStateOf(s.weatherCity ?: "") }
    var cityStatus by remember { mutableStateOf<String?>(null) }

    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            container.weather.useMyLocation()
            scope.launch { cityStatus = if (container.weather.refresh(force = true)) "Using your rough location" else "Couldn't get a location yet" }
        }
    }
    LaunchedEffect(tick) { calendars = withContext(Dispatchers.IO) { container.calendar.calendars() } }

    SubScreen("Home cards", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Calendars for the Now card", style = MaterialTheme.typography.titleMedium)
            if (!container.calendar.hasPermission()) {
                Text("Calendar access is off.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { calPerm.launch(Manifest.permission.READ_CALENDAR) }) { Text("Allow calendar") }
            } else {
                Text(
                    if (s.calendarIds.isEmpty()) "Showing all calendars. Tick some to show only those." else "Showing ${s.calendarIds.size} picked.",
                    style = MaterialTheme.typography.bodySmall,
                )
                calendars.forEach { cal ->
                    val checked = cal.id in s.calendarIds
                    Row(
                        Modifier.fillMaxWidth().clickable { toggleCal(container, cal.id, !checked) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(cal.name, style = MaterialTheme.typography.bodyLarge)
                            cal.account?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        Checkbox(checked = checked, onCheckedChange = { toggleCal(container, cal.id, it) })
                    }
                }
                if (s.calendarIds.isNotEmpty()) TextButton(onClick = { container.settings.update { it.copy(calendarIds = emptySet()) } }) { Text("Show all calendars") }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Weather", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    s.weatherCity != null -> "Location: ${s.weatherCity}"
                    container.weather.hasLocationPermission() -> "Location: your rough location"
                    else -> "Not set up yet."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(city, { city = it }, Modifier.weight(1f), label = { Text("City") }, singleLine = true)
                TextButton(enabled = city.isNotBlank(), onClick = {
                    cityStatus = "Looking up…"
                    scope.launch {
                        val place = container.weather.setCity(city)
                        cityStatus = place?.let { "Set to ${it.name}" } ?: "Couldn't find that city (or no internet)"
                    }
                }) { Text("Set") }
            }
            OutlinedButton(onClick = { locPerm.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text("Use my rough location instead") }
            cityStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
            ToggleRow("Use °C", null, s.useCelsius) { v ->
                container.settings.update { it.copy(useCelsius = v) }
                scope.launch { container.weather.refresh(force = true) }
            }
            Text(
                "Weather comes from Open-Meteo (free, no account). The only thing sent is your location rounded to about 1 km.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

private fun toggleCal(container: AppContainer, id: Long, on: Boolean) {
    container.settings.update { it.copy(calendarIds = if (on) it.calendarIds + id else it.calendarIds - id) }
}
