package dev.landen.env.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.ideas.model.ModelStore
import kotlinx.coroutines.launch

@Composable
internal fun GmailPage(c: AppContainer, onBack: () -> Unit) {
    val state by c.gmail.state.collectAsStateWithLifecycle()
    val connect = rememberGoogleConnect(c.gmail.access, onToken = c.gmail::connected)
    Page(SettingsPage.Gmail.title, onBack) {
        PageCard {
            Text(
                when {
                    state.on && state.needsReconnect -> "Needs reconnecting"
                    state.on -> state.email ?: "On"
                    else -> "Off"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "Unread mail from your personal inbox comes into the Feed like any other notification, sorted with the rest. Read it anywhere and it leaves. " +
                    "Phone Env can only read it, never send or delete. School Outlook keeps coming in as notifications.",
                style = MaterialTheme.typography.bodyMedium,
            )
            ConnectButtons(
                on = state.on,
                needsReconnect = state.needsReconnect,
                name = "Gmail",
                refresh = "Refresh now",
                busy = state.loading,
                onConnect = connect.start,
                onRefresh = { c.gmail.refresh(0) },
                onDisconnect = { c.gmail.disconnect() },
            )
            (connect.problem ?: state.error)?.let { Small(it, MaterialTheme.colorScheme.error) }
        }
        if (!state.on) GoogleSetupSteps(api = "Gmail API")
    }
}

/**
 * Getting Gemma 3 1B onto the phone, and Import. The download and Google's license are yours to do
 * on Hugging Face; the app copies the file in, checks it and pins it.
 */
@Composable
internal fun AiModelPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by c.modelStore.state.collectAsStateWithLifecycle()
    val s by c.settings.state.collectAsStateWithLifecycle()
    val usage = remember(state) { c.modelStore.usage() }
    var note by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            note = null
            if (c.modelStore.import(uri) is ModelStore.State.Ready) {
                note = "Imported. You can delete the copy in Downloads."
                c.modelRunner.wakeIfWaiting()
            }
        }
    }
    val ready = state as? ModelStore.State.Ready

    Page(SettingsPage.AiModel.title, onBack) {
        PageCard {
            Text(
                "A small model that runs on the phone reads messages the plain rules can't, and understands loosely worded shake commands. " +
                    "Nothing leaves the phone, and everything works without it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (ready != null) {
                CardSwitch("Use the model", "Gemma 3 1B, ${ready.sizeMb} MB", checked = s.modelOn) { on -> c.settings.update { it.copy(modelOn = on) } }
                Small(
                    "Today it read ${usage.runsToday} messages in ${"%.1f".format(usage.secondsToday)} s (at most ${ModelStore.DAILY_CAP} a day)." +
                        (usage.lastError?.let { " Last problem: $it." } ?: ""),
                )
            }
            when (val now = state) {
                is ModelStore.State.Importing -> Small("Importing, ${now.copiedMb} MB so far")
                is ModelStore.State.Problem -> Small(now.why, MaterialTheme.colorScheme.error)
                else -> note?.let { Small(it, MaterialTheme.colorScheme.primary) }
            }
        }
        SectionLabel(if (ready == null) "Getting it" else "The file")
        PageCard {
            if (ready == null) {
                NumberedText(1, "On the phone, sign in at huggingface.co (a free account).")
                NumberedText(2, "Open the model page and accept Google's Gemma license. That part is yours to do.")
                NumberedText(3, "Under Files, download gemma3-1b-it-int4.litertlm (584 MB).")
                NumberedText(4, "Tap Import and pick that file.")
            } else {
                CopyLine("Checked against Google's file (SHA-256)", ready.sha256)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, enabled = state !is ModelStore.State.Importing) {
                    Text(if (ready != null) "Import again" else "Import")
                }
                if (ready == null) {
                    OutlinedButton(onClick = {
                        context.startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/litert-community/Gemma3-1B-IT")))
                    }) { Text("Open the model page") }
                } else {
                    TextButton(onClick = { note = null; c.modelStore.delete() }) { Text("Delete it") }
                }
            }
        }
    }
}

@Composable
internal fun PrivateSpacePage(c: AppContainer, onBack: () -> Unit) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val space by c.apps.privateSpace.collectAsStateWithLifecycle()
    Page(SettingsPage.PrivateSpace.title, onBack) {
        PageCard {
            if (!space.exists) {
                Text("There's no Private Space on this phone. You can make one in Android Settings → Security and privacy → Private Space.", style = MaterialTheme.typography.bodyMedium)
                return@PageCard
            }
            CardSwitch("Show its apps in search", "Marked Private. They still need your lock to open", checked = s.showPrivateSpace) { on ->
                c.settings.update { it.copy(showPrivateSpace = on) }
            }
            if (s.showPrivateSpace) {
                if (space.locked) OutlinedButton(onClick = { c.apps.unlockPrivateSpace() }) { Text("Unlock Private Space") }
                else OutlinedButton(onClick = { c.apps.lockPrivateSpace() }) { Text("Lock it again") }
            }
            Small("Lock Party's rules work the same on these apps.")
        }
    }
}
