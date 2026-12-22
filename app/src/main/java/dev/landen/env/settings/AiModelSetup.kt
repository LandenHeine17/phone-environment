package dev.landen.env.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.ideas.model.ModelStore
import kotlinx.coroutines.launch

/**
 * Setup → AI model (M13): the steps to get Gemma 3 1B onto the phone, and Import. The download and
 * Google's license are yours to do on Hugging Face; the app copies the file in, checks it and pins it.
 */
@Composable
fun AiModelSection(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by container.modelStore.state.collectAsStateWithLifecycle()
    val settings by container.settings.state.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            note = null
            val r = container.modelStore.import(uri)
            note = when (r) {
                is ModelStore.State.Ready -> "Imported. You can delete the copy in Downloads to get the space back."
                is ModelStore.State.Problem -> r.why
                else -> null
            }
            if (r is ModelStore.State.Ready) container.modelRunner.wakeIfWaiting()
        }
    }
    val usage = remember(state) { container.modelStore.usage() }

    Extra(
        icon = EnvIcons.Bolt,
        title = "AI model for calendar ideas",
        status = when (val s = state) {
            is ModelStore.State.Ready -> if (settings.modelOn) "On · Gemma 3 1B" else "Imported, turned off"
            is ModelStore.State.Importing -> "Importing… ${s.copiedMb} MB"
            is ModelStore.State.Problem -> "Needs attention"
            ModelStore.State.None -> "Not imported (rules only)"
        },
        on = state is ModelStore.State.Ready && settings.modelOn,
    ) {
        Text(
            "A small model that runs on the phone reads the messages the rules can't (\"are you coming Sat?\"). " +
                "Nothing leaves the phone. Until it's imported, calendar ideas use rules only and ask you more often.",
            style = MaterialTheme.typography.bodyMedium,
        )
        NumberedText(1, "In the phone's browser, sign in to huggingface.co (a free account).")
        NumberedText(2, "Open the litert-community/Gemma3-1B-IT model page and accept Google's Gemma license there. That agreement is yours to make; the app can't do it for you.")
        NumberedText(3, "Under Files, download gemma3-1b-it-int4.litertlm (584 MB). It lands in Downloads.")
        NumberedText(4, "Tap Import below and pick that file. The app copies it into its own storage and checks it.")
        NumberedText(5, "Delete the copy in Downloads if you want the space back.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, enabled = state !is ModelStore.State.Importing) {
                Text(if (state is ModelStore.State.Ready) "Import again" else "Import")
            }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/litert-community/Gemma3-1B-IT")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("Open the model page") }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        (state as? ModelStore.State.Problem)?.let { Text(it.why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        (state as? ModelStore.State.Ready)?.let { ready ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Use the model", style = MaterialTheme.typography.bodyLarge)
                    Text("Off = rules only.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = settings.modelOn, onCheckedChange = { on -> container.settings.update { it.copy(modelOn = on) } })
            }
            Text(
                "Today: read ${usage.runsToday} messages in ${"%.1f".format(usage.secondsToday)} s of work (at most ${ModelStore.DAILY_CAP} a day)." +
                    (usage.lastError?.let { " Last problem: $it." } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("File check (SHA-256). It matched Google's published file, so it was imported:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
            Text(
                ready.sha256,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SHA-256", ready.sha256))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
                TextButton(onClick = { container.modelStore.delete() }) { Text("Delete the model (${ready.sizeMb} MB)") }
            }
        }
    }
}
