package dev.landen.env.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.tasks.TasksAuth
import dev.landen.env.tasks.TasksClient
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Setup → Google Tasks (M14, optional). Without it To-do keeps working on the phone, exactly as
 * before. With it, To-do is your "Phone Env" Google Tasks list and the phone keeps the last copy.
 */
@Composable
internal fun GoogleTasksSection(container: AppContainer, sha1: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by container.tasksSync.state.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        when (val auth = container.tasksClient.finish(context, result.data)) {
            is TasksAuth.Token -> { message = null; container.tasksSync.connected(auth.token) }
            is TasksAuth.Failed -> message = auth.why
            is TasksAuth.NeedsYou -> message = "Google didn't finish signing in. Try again."
        }
    }
    fun connect() {
        message = null
        scope.launch {
            when (val auth = container.tasksClient.authorize(context)) {
                is TasksAuth.Token -> container.tasksSync.connected(auth.token)
                is TasksAuth.NeedsYou -> runCatching {
                    launcher.launch(IntentSenderRequest.Builder(auth.intent.intentSender).build())
                }.onFailure { message = "Couldn't open Google's sign-in." }
                is TasksAuth.Failed -> message = auth.why
            }
        }
    }
    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    Extra(
        icon = Icons.Filled.Check,
        title = "Google Tasks for To-do",
        status = when {
            state.on && state.needsReconnect -> "Needs reconnecting"
            state.on && state.syncing -> "Syncing…"
            state.on && state.syncedAt > 0 -> "Synced ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.syncedAt))}"
            state.on -> "On"
            else -> "Off (To-do stays on the phone)"
        },
        on = state.on && !state.needsReconnect,
    ) {
        Text(
            "To-do becomes a Google Tasks list called \"${TasksClient.LIST_TITLE}\", so it's on your laptop and Google Calendar too. " +
                "The phone keeps the last copy, so To-do still works with no signal. Phone Env only touches that one list. " +
                "Google needs a free one-time setup first, about 10 minutes on a computer (skip steps 1, 3 and 4 if you already did Personal Gmail):",
            style = MaterialTheme.typography.bodyMedium,
        )
        NumberedText(1, "Go to console.cloud.google.com and create a project (any name, like Phone Env).")
        NumberedText(2, "APIs & Services → Library → search \"Google Tasks API\" → Enable.")
        NumberedText(3, "OAuth consent screen: External, app name Phone Env, your email. Leave it in Testing and add your Google account under Test users.")
        NumberedText(4, "Credentials → Create credentials → OAuth client ID → Android. Paste the package name and SHA-1 below.")
        CopyLine("Package name", context.packageName) { copy("Package name", context.packageName) }
        if (sha1 != null) CopyLine("SHA-1", sha1) { copy("SHA-1", sha1) }
        NumberedText(5, "Back here, tap Connect and pick your account. Google warns the app isn't verified: that's your own project, so tap Continue.")
        Text(
            "To-dos already on the phone go up to the list on the first sync. Disconnecting keeps them on the phone and leaves the list in Google Tasks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.on || state.needsReconnect) {
                Button(onClick = { connect() }) { Text(if (state.needsReconnect) "Reconnect" else "Connect Google Tasks") }
            } else {
                OutlinedButton(onClick = { container.tasksSync.refresh(0) }, enabled = !state.syncing) { Text("Sync now") }
            }
            if (state.on) OutlinedButton(onClick = { container.tasksSync.disconnect() }) { Text("Disconnect") }
        }
        (message ?: state.error)?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
