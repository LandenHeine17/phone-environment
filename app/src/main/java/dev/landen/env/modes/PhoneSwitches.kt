package dev.landen.env.modes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.settings.CardSwitch
import dev.landen.env.settings.LaptopCommand
import dev.landen.env.looks.ModeLook
import kotlinx.coroutines.flow.first

/** What a mode changes on the whole phone. Both need the laptop command; without it they say so and stay off. */
@Composable
internal fun PhoneSwitches(look: ModeLook, container: AppContainer, onLook: (ModeLook) -> Unit) {
    val allowed by container.systemLook.allowed.collectAsStateWithLifecycle()
    var showHow by remember { mutableStateOf(false) }
    Heading("The whole phone")
    CardSwitch(
        "Gray screen",
        when {
            allowed -> "Everything goes gray while this mode is on"
            look.grayscale -> "Wanted, but it needs one command from your laptop first"
            else -> "Needs one command from your laptop"
        },
        checked = look.grayscale && allowed,
        enabled = allowed,
    ) { onLook(look.copy(grayscale = it)) }
    CardSwitch(
        "Quiet status bar",
        if (allowed) "Hides most status bar icons. Some Samsung versions ignore this" else "Needs the same command",
        checked = look.quietStatusBar && allowed,
        enabled = allowed,
    ) { onLook(look.copy(quietStatusBar = it)) }
    if (!allowed) {
        if (showHow) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { LaptopCommand(container) }
        else TextButton(onClick = { showHow = true }) { Text("Show me the command") }
    }
}
