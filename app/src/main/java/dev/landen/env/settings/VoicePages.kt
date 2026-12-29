package dev.landen.env.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.ideas.model.ModelStore
import dev.landen.env.voice.CommandActivity
import dev.landen.env.voice.VoiceLaunchActivity

/** Opening apps by voice: the microphone, the twist and how hard, and the side key. */
@Composable
internal fun VoiceLaunchPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    val listening by c.twist.listening.collectAsStateWithLifecycle()
    val lastTwist by c.twist.lastTwist.collectAsStateWithLifecycle()
    val keptAlive by c.twist.keptAlive.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    var answers by remember { mutableIntStateOf(0) }
    val ask = rememberPermissionAsk { answers++ }
    val mic = remember(returns, answers) { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }

    Page(SettingsPage.VoiceLaunch.title, nav::back) {
        PageCard {
            Text(
                "Twist your wrist twice or double-press the side key, say an app's name, and it opens. If it isn't sure, it asks again.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Step("Microphone", done = mic) { ask(listOf(Manifest.permission.RECORD_AUDIO)) }
            Button(onClick = { VoiceLaunchActivity.open(context, from = "setup") }, enabled = mic) { Text("Try it now") }
        }
        SectionLabel("Two wrist twists")
        PageCard {
            CardSwitch(
                "Watch for twists",
                when {
                    !c.twist.hasGyroscope -> "This phone has no gyroscope"
                    !s.voiceTwist -> "Off"
                    listening -> "Watching now. Only while the screen is on"
                    else -> "Paused (screen off, safe mode, or a voice screen is up)"
                },
                checked = s.voiceTwist,
            ) { on -> c.settings.update { it.copy(voiceTwist = on) } }
            if (s.voiceTwist) {
                StrengthChips(s.voiceTwistSensitivity) { i -> c.settings.update { it.copy(voiceTwistSensitivity = i) } }
                Small("Out and back twice, quickly, then hold still. Opens by accident? Pick Firm. Doesn't notice? Pick Light." + last("twist", lastTwist))
                StaysAwake(keptAlive, nav)
            }
        }
        SectionLabel("Side key")
        PageCard {
            NumberedText(1, "Android Settings → Advanced features → Side button.")
            NumberedText(2, "Turn on Double press and choose Open app.")
            NumberedText(3, "Pick \"Voice launch\" (not \"Phone Env\", which opens Home).")
            OutlinedButton(onClick = { context.startSafely(Intent(Settings.ACTION_SETTINGS)) }) { Text("Open Android Settings") }
        }
    }
}

/** Shake commands: on or off, how hard, and what they're allowed to use. */
@Composable
internal fun ShakeCommandsPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    val listening by c.twist.shakeListening.collectAsStateWithLifecycle()
    val lastShake by c.twist.lastShake.collectAsStateWithLifecycle()
    val keptAlive by c.twist.keptAlive.collectAsStateWithLifecycle()
    val model by c.modelStore.state.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    var answers by remember { mutableIntStateOf(0) }
    val ask = rememberPermissionAsk { answers++ }
    val allowed = remember(returns, answers) {
        listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS)
            .filter { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }.toSet()
    }
    val mic = Manifest.permission.RECORD_AUDIO in allowed

    @Composable
    fun Allow(text: String, permission: String) = Step(text, done = permission in allowed) { ask(listOf(permission)) }

    Page(SettingsPage.ShakeCommands.title, nav::back) {
        PageCard {
            Text(
                "Chop the phone twice, like Motorola's flashlight, and say it: \"add milk to my list\", \"wake me up at 7\", \"set a timer for 5 minutes\", \"make a note: the gate code is 4417\", \"call mom\", \"text Sam I'm on my way\".",
                style = MaterialTheme.typography.bodyMedium,
            )
            CardSwitch(
                "Watch for chops",
                when {
                    !c.twist.canShake -> "This phone doesn't have the motion sensors for it"
                    !s.voiceShake -> "Off"
                    listening -> "Watching now. Only while the screen is on"
                    else -> "Paused (screen off, safe mode, or a voice screen is up)"
                },
                checked = s.voiceShake,
            ) { on -> c.settings.update { it.copy(voiceShake = on) } }
            if (s.voiceShake) {
                StrengthChips(s.voiceShakeSensitivity) { i -> c.settings.update { it.copy(voiceShakeSensitivity = i) } }
                Small("Opens by accident? Pick Firm. Doesn't notice? Pick Light." + last("shake", lastShake))
                StaysAwake(keptAlive, nav)
            }
            Button(onClick = { CommandActivity.open(context) }, enabled = mic) { Text("Try it now") }
        }
        SectionLabel("What it can use")
        PageCard {
            Allow("Microphone", Manifest.permission.RECORD_AUDIO)
            Allow("Contacts, so names turn into numbers. Never saved or sent", Manifest.permission.READ_CONTACTS)
            Allow("Calls. Without it, the Phone app opens with the number in", Manifest.permission.CALL_PHONE)
            Allow("Texts. Without it, Messages opens with your text written", Manifest.permission.SEND_SMS)
            Small("To-dos, notes, alarms and timers happen right away, with Undo for all but timers. Calls and texts always show who and what first, and wait for your tap.")
        }
        val modelOn = model is ModelStore.State.Ready && s.modelOn
        PageText(
            if (modelOn) "The on-phone AI is on, so you can say things loosely, like \"we're out of milk\"."
            else "With the on-phone AI you could say things loosely, like \"we're out of milk\".",
        )
        if (!modelOn) TextButton(onClick = { nav.open(SettingsPage.AiModel) }) { Text("Set up the on-phone AI") }
    }
}

private fun last(what: String, at: Long) = if (at > 0) " Last $what: ${ago(at)}." else ""

/** Whether Android is letting it watch while you're in other apps. */
@Composable
private fun StaysAwake(keptAlive: Boolean, nav: SettingsNav) {
    if (keptAlive) {
        Small("One quiet \"Voice launch\" notification keeps this working in other apps. You can hide it: hold it, then turn it off.")
    } else {
        Small("Only works inside Phone Env right now. Go to Home once. If this stays, let Phone Env keep running in Finish setup.", MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { nav.open(SettingsPage.Setup) }) { Text("Open Finish setup") }
    }
}
