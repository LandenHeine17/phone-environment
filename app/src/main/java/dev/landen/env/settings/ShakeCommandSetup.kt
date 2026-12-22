package dev.landen.env.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.ideas.model.ModelStore
import dev.landen.env.voice.CommandActivity
import dev.landen.env.voice.ShakeDetector

/** Setup → Shake commands: on/off and strength, the permissions it uses, and whether the AI model is in. */
@Composable
internal fun ShakeCommandSection(container: AppContainer, settings: EnvSettings, tick: Int) {
    val context = LocalContext.current
    var asked by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    @Suppress("UNUSED_EXPRESSION") tick
    @Suppress("UNUSED_EXPRESSION") asked
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val mic = has(Manifest.permission.RECORD_AUDIO)
    val listening by container.twist.shakeListening.collectAsStateWithLifecycle()
    val lastShake by container.twist.lastShake.collectAsStateWithLifecycle()
    val keptAlive by container.twist.keptAlive.collectAsStateWithLifecycle()
    val model by container.modelStore.state.collectAsStateWithLifecycle()

    Extra(
        icon = EnvIcons.Bolt,
        title = "Shake commands",
        status = when {
            !settings.voiceShake -> "Off"
            !mic -> "Needs the microphone"
            else -> "On: chop twice"
        },
        on = mic && settings.voiceShake,
    ) {
        Text(
            "Chop the phone twice, like Motorola's flashlight, and say what you need: \"add milk to my list\", \"call mom\", \"text Sam I'm on my way\". " +
                "To-dos go straight in, with Undo. Calls and texts show who and what first, and wait for your tap. " +
                "On the lock screen it listens right away and does it after you unlock.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Step(1, "Let Phone Env use the microphone.", done = mic, button = "Allow") { launcher.launch(Manifest.permission.RECORD_AUDIO) }
        Step(2, "Contacts, so names turn into numbers. Read on the phone, never saved or sent.", done = has(Manifest.permission.READ_CONTACTS), button = "Allow") {
            launcher.launch(Manifest.permission.READ_CONTACTS)
        }
        Step(3, "Calls (optional). Without it, the Phone app opens with the number in it.", done = has(Manifest.permission.CALL_PHONE), button = "Allow") {
            launcher.launch(Manifest.permission.CALL_PHONE)
        }
        Step(4, "Texts (optional). Without it, Messages opens with your text written.", done = has(Manifest.permission.SEND_SMS), button = "Allow") {
            launcher.launch(Manifest.permission.SEND_SMS)
        }
        Text(
            when {
                model is ModelStore.State.Ready && settings.modelOn -> "The on-phone AI model is on, so you can say it loosely (\"we're out of milk\")."
                model is ModelStore.State.Ready -> "The AI model is imported but turned off, so only the plain ways of saying it work. Turn it on under AI model."
                else -> "Without the AI model, the plain ways of saying it work. Import it under AI model to say things loosely (\"we're out of milk\")."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Double chop", style = MaterialTheme.typography.bodyLarge)
                Text(
                    when {
                        !container.twist.canShake -> "This phone doesn't have the motion sensors for it."
                        !settings.voiceShake -> "Off."
                        listening -> "Watching now. Only while the screen is on."
                        else -> "Paused (screen off, safe mode, or a voice screen is up)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = settings.voiceShake, onCheckedChange = { on -> container.settings.update { it.copy(voiceShake = on) } })
        }
        if (settings.voiceShake) {
            Text("How hard to chop", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShakeDetector.Sensitivity.entries.forEachIndexed { i, s ->
                    FilterChip(
                        selected = settings.voiceShakeSensitivity == i,
                        onClick = { container.settings.update { it.copy(voiceShakeSensitivity = i) } },
                        label = {
                            Text(
                                when (s) {
                                    ShakeDetector.Sensitivity.Low -> "Firm"
                                    ShakeDetector.Sensitivity.Medium -> "Normal"
                                    ShakeDetector.Sensitivity.High -> "Light"
                                },
                            )
                        },
                    )
                }
            }
            Text(
                "If it opens by accident, pick Firm. If your chops don't register, pick Light." +
                    (if (lastShake > 0) " Last shake: ${ago(lastShake)}." else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!keptAlive) {
                Text(
                    "Not running in the background yet, so chops only work while Phone Env is open. Go to Home once; if this stays, allow \"Battery: don't put this app to sleep\" above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Button(onClick = { CommandActivity.open(context) }, enabled = mic) { Text("Try it now") }
    }
}
