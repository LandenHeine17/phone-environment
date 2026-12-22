package dev.landen.env.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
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
import androidx.compose.material3.OutlinedButton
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
import dev.landen.env.voice.TwistDetector
import dev.landen.env.voice.VoiceLaunchActivity

/** Setup → Voice launch: twist on/off and strength, the mic, and how to put it on the side key. */
@Composable
internal fun VoiceLaunchSection(container: AppContainer, settings: EnvSettings, tick: Int) {
    val context = LocalContext.current
    var micTick by remember { mutableIntStateOf(0) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micTick++ }
    @Suppress("UNUSED_EXPRESSION") tick
    @Suppress("UNUSED_EXPRESSION") micTick
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val access = SystemChecks.hasNotificationAccess(context)
    val listening by container.twist.listening.collectAsStateWithLifecycle()
    val lastTwist by container.twist.lastTwist.collectAsStateWithLifecycle()
    val keptAlive by container.twist.keptAlive.collectAsStateWithLifecycle()

    Extra(
        icon = EnvIcons.Mic,
        title = "Voice launch",
        status = when {
            !mic -> "Needs the microphone"
            settings.voiceTwist -> "On: twist twice or use the side key"
            else -> "Side key only"
        },
        on = mic,
    ) {
        Text(
            "Twist your wrist twice (or double-press the side key), say an app's name, and it opens. " +
                "It only opens when it's sure; otherwise it says \"Didn't catch that\" and listens again. " +
                "On the lock screen it listens right away, and the app opens after you unlock.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Step(1, "Let Phone Env use the microphone.", done = mic, button = "Allow") {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Two wrist twists", style = MaterialTheme.typography.bodyLarge)
                Text(
                    when {
                        !container.twist.hasGyroscope -> "This phone has no gyroscope."
                        !settings.voiceTwist -> "Off."
                        listening -> "Watching now. Only while the screen is on."
                        else -> "Paused (screen off, safe mode, or the voice screen is up)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = settings.voiceTwist, onCheckedChange = { on -> container.settings.update { it.copy(voiceTwist = on) } })
        }
        if (settings.voiceTwist) {
            Text("How hard to twist", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TwistDetector.Sensitivity.entries.forEachIndexed { i, s ->
                    FilterChip(
                        selected = settings.voiceTwistSensitivity == i,
                        onClick = { container.settings.update { it.copy(voiceTwistSensitivity = i) } },
                        label = {
                            Text(
                                when (s) {
                                    TwistDetector.Sensitivity.Low -> "Firm"
                                    TwistDetector.Sensitivity.Medium -> "Normal"
                                    TwistDetector.Sensitivity.High -> "Light"
                                },
                            )
                        },
                    )
                }
            }
            Text(
                "Twist out and back twice, quickly, then hold still for a moment. If it still opens by accident, pick Firm. If your twists don't register, pick Light." +
                    (if (lastTwist > 0) " Last twist: ${ago(lastTwist)}." else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (keptAlive) "Keeps one quiet \"Voice launch\" notification at the bottom of your panel so Android doesn't pause twists in other apps. You can hide it (long-press it → turn off) and twists keep working."
                else "Not running in the background yet, so twists only work while Phone Env is open. Go to Home once; if this stays, allow \"Battery: don't put this app to sleep\" above.",
                style = MaterialTheme.typography.bodySmall,
                color = if (keptAlive) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            if (!access) {
                Text(
                    "Notification access is off. Twists can still work, but turning it on helps Android keep Phone Env running.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Text("Side key", style = MaterialTheme.typography.labelLarge)
        NumberedText(1, "Open Settings → Advanced features → Side button.")
        NumberedText(2, "Turn on Double press and choose Open app.")
        NumberedText(3, "Pick \"Voice launch\" from the list (not \"Phone Env\", which opens Home).")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { context.startSafely(Intent(Settings.ACTION_SETTINGS)) }) { Text("Open Settings") }
            Button(onClick = { VoiceLaunchActivity.open(context, from = "setup") }, enabled = mic) { Text("Try it now") }
        }
    }
}

internal fun ago(t: Long): String {
    val s = (System.currentTimeMillis() - t) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        else -> "${s / 3600} h ago"
    }
}
