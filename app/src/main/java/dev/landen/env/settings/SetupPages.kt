package dev.landen.env.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.extras.KeepDark
import dev.landen.env.extras.WentLight
import dev.landen.env.looks.ModeLook
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** The things only you can allow, each with its button until it's done. */
@Composable
internal fun SetupPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val allowed by c.systemLook.allowed.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    var answers by remember { mutableIntStateOf(0) }
    val homeRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answers++ }
    val ask = rememberPermissionAsk { answers++ }
    val facts = remember(returns, answers, settings, allowed) { SetupFacts.read(context, c) }

    Page(SettingsPage.Setup.title, nav::back, subtitle = "${facts.steps.size - facts.missing.size} of ${facts.steps.size} done") {
        facts.steps.forEach { step ->
            val done = facts.done(step)
            when (step) {
                SetupStep.HomeApp -> SetupItem(done, "Default Home app", "So the Home button lands here instead of One UI Home.", "Set as default") {
                    val request = SystemChecks.requestDefaultHomeIntent(context)
                    if (request != null) runCatching { homeRole.launch(request) }.onFailure { context.startSafely(SystemChecks.homeSettingsIntent()) }
                    else context.startSafely(SystemChecks.homeSettingsIntent())
                }
                SetupStep.Notifications -> SetupItem(
                    done,
                    "Notification access",
                    "Lets the Feed read notifications. Nothing leaves the phone. If the switch is greyed out (\"Restricted setting\"), " +
                        "tap App info, then ⋮ at the top right → Allow restricted settings, and try again.",
                    "Open",
                    second = "App info",
                    onSecond = { context.startSafely(SystemChecks.appInfoIntent(context)) },
                ) { context.startSafely(SystemChecks.notificationAccessIntent(context), SystemChecks.notificationAccessListIntent()) }
                SetupStep.Battery -> SetupItem(
                    done,
                    "Keep it running",
                    "Samsung stops apps in the background. Allow this, then open Android Settings → Battery → Background usage limits → " +
                        "Never sleeping apps and add Phone Env.",
                    "Allow",
                ) { context.startSafely(SystemChecks.batteryExemptionIntent(context), SystemChecks.appInfoIntent(context)) }
                SetupStep.Calendar -> SetupItem(done, "Google Calendar", "Shows what's next on Home, from the Google calendars that sync to this phone.", "Allow calendar") {
                    ask(listOf(Manifest.permission.READ_CALENDAR))
                }
                SetupStep.Weather -> SetupItem(
                    done,
                    "Weather",
                    "Use your rough location, or type a city.",
                    "Allow rough location",
                    second = "Type a city",
                    onSecond = { nav.open(SettingsPage.Weather) },
                ) { ask(listOf(Manifest.permission.ACCESS_COARSE_LOCATION)) }
                SetupStep.Microphone -> SetupItem(done, "Microphone", "For opening apps by voice and shake commands.", "Allow microphone") {
                    ask(listOf(Manifest.permission.RECORD_AUDIO))
                }
                SetupStep.LaptopCommand -> SetupItem(done, "Dark and gray screen", "Keeping the phone dark and a mode's gray screen need one command from your laptop.", "Show me") {
                    nav.open(SettingsPage.PhoneLook)
                }
            }
        }
        if (facts.missing.isEmpty()) PageText("That's everything.")
    }
}

@Composable
private fun SetupItem(
    done: Boolean,
    title: String,
    body: String,
    button: String,
    second: String? = null,
    onSecond: () -> Unit = {},
    onClick: () -> Unit,
) = PageCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DoneDot(done)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
    if (!done) {
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onClick) { Text(button) }
            if (second != null) OutlinedButton(onClick = onSecond) { Text(second) }
        }
    }
}

/** Staying dark, gray screen, quieter status bar and fast animations: the one laptop command, then what to do with it. */
@Composable
internal fun PhoneLookPage(c: AppContainer, onBack: () -> Unit) {
    val allowed by c.systemLook.allowed.collectAsStateWithLifecycle()
    val fast by c.systemLook.fastAnimations.collectAsStateWithLifecycle()
    val dark by c.keepDark.on.collectAsStateWithLifecycle()
    val wentLight by c.keepDark.last.collectAsStateWithLifecycle()
    val modes by remember { c.modeRepository.observeModes().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val looks by c.looks.looks.collectAsStateWithLifecycle()

    Page(SettingsPage.PhoneLook.title, onBack) {
        PageCard { LaptopCommand(c) }
        SectionLabel("Dark mode")
        RowGroup {
            SwitchRow(
                "Keep the phone dark",
                checked = dark && allowed,
                onCheckedChange = { c.keepDark.set(it) },
                subtitle = "If anything turns the phone light, it goes dark again. Switch this off to use light mode",
                enabled = allowed,
            )
        }
        wentLight?.let { PageText(wentLightText(it, java.time.ZoneId.systemDefault())) }
        SectionLabel("Gray screen while a mode is on")
        RowGroup {
            modes.forEachIndexed { i, mode ->
                if (i > 0) GroupDivider()
                val look = looks[mode.id] ?: ModeLook()
                SwitchRow(
                    mode.name,
                    // Without the permission it can't be gray, so it doesn't look on.
                    checked = look.grayscale && allowed,
                    onCheckedChange = { on -> c.looks.set(mode.id, look.copy(grayscale = on)) },
                    subtitle = if (look.grayscale && !allowed) "Goes gray once you've run the command" else null,
                    enabled = allowed,
                )
            }
        }
        SectionLabel("Everywhere")
        RowGroup {
            SwitchRow(
                "Faster animations",
                checked = fast && allowed,
                onCheckedChange = { c.systemLook.setFastAnimations(it) },
                subtitle = "Opening and closing apps feels snappier",
                enabled = allowed,
            )
        }
        PageText("A mode can also hide most status bar icons: open it under Modes. The gray screen and the icons go back the way they were when the mode ends.")
        PageText("If you ever uninstall Phone Env, turn these off first so the phone isn't left gray.")
    }
}

/** "Last went light Dec 25, 11:16 PM, 2 seconds after Morning came on. ..." */
internal fun wentLightText(l: WentLight, zone: java.time.ZoneId): String {
    val time = java.time.Instant.ofEpochMilli(l.at).atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a", java.util.Locale.US))
    val seconds = l.sinceMode / 1000
    val mode = when {
        seconds < 1 -> "right as ${l.mode} came on"
        seconds == 1L -> "a second after ${l.mode} came on"
        seconds < 120 -> "$seconds seconds after ${l.mode} came on"
        else -> "with ${l.mode} on"
    }
    val then = when (l.fixed) {
        true -> "Phone Env put it back to dark."
        false -> "Phone Env tried to put it back, but the phone stayed light."
        null -> ""
    }
    return listOf("Last went light $time, $mode.", KeepDark.cause(l.setting), then).filter { it.isNotEmpty() }.joinToString(" ")
}

/** The command to run once from a laptop, with a copy button, and whether it has worked. */
@Composable
internal fun LaptopCommand(c: AppContainer) {
    val allowed by c.systemLook.allowed.collectAsStateWithLifecycle()
    var checked by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        DoneDot(allowed)
        Spacer(Modifier.width(12.dp))
        Text(if (allowed) "On. Your laptop's part is done" else "Off until you run one command", style = MaterialTheme.typography.titleMedium)
    }
    if (allowed) {
        Small("It stays on through updates. Only uninstalling Phone Env undoes it.")
        return
    }
    Small("Android only gives this permission from a computer. You do it once and it stays on through every update.")
    NumberedText(1, "On the phone: Settings → About phone → Software information, tap Build number 7 times. Then Settings → Developer options → turn on USB debugging.")
    NumberedText(2, "Plug the phone into your laptop and tap Allow on the phone.")
    NumberedText(3, "Run this on the laptop:")
    CopyLine("Command", c.systemLook.command)
    Small("If it says adb isn't found, install it first. On Fedora: sudo dnf install android-tools")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { c.systemLook.refresh(); checked = true }) { Text("Check again") }
        if (checked) Small("Not there yet.", MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun WeatherPage(c: AppContainer, onBack: () -> Unit) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var city by remember { mutableStateOf(s.weatherCity.orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    val ask = rememberPermissionAsk { ok ->
        if (ok) {
            c.weather.useMyLocation()
            scope.launch { status = if (c.weather.refresh(force = true)) "Using your rough location" else "Couldn't get a location yet" }
        }
    }
    Page(SettingsPage.Weather.title, onBack) {
        PageCard {
            Text(
                when {
                    s.weatherCity != null -> "For ${s.weatherCity}"
                    c.weather.hasLocationPermission() -> "For where you are"
                    else -> "Not set up yet"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(city, { city = it }, Modifier.weight(1f), label = { Text("City") }, singleLine = true)
                TextButton(enabled = city.isNotBlank(), onClick = {
                    status = "Looking it up…"
                    scope.launch { status = c.weather.setCity(city)?.let { "Set to ${it.name}" } ?: "Couldn't find that city, or there's no internet" }
                }) { Text("Set") }
            }
            OutlinedButton(onClick = { ask(listOf(Manifest.permission.ACCESS_COARSE_LOCATION)) }) { Text("Use my rough location") }
            status?.let { Small(it) }
        }
        RowGroup(Modifier.padding(top = 8.dp).fillMaxWidth()) {
            SwitchRow("Use °C", checked = s.useCelsius, onCheckedChange = { on ->
                c.settings.update { it.copy(useCelsius = on) }
                scope.launch { c.weather.refresh(force = true) }
            })
        }
        PageText("Weather comes from Open-Meteo. It only gets your location rounded to about 1 km.")
    }
}
