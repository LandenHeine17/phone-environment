package dev.landen.env.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.google.GoogleAccess
import dev.landen.env.google.GoogleAuth
import kotlinx.coroutines.launch

/** Connecting one kind of Google access: what to call to start, and what went wrong if it did. */
internal class GoogleConnect(val problem: String?, val start: () -> Unit)

@Composable
internal fun rememberGoogleConnect(access: GoogleAccess, onToken: (String) -> Unit): GoogleConnect {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val use by rememberUpdatedState(onToken)
    var problem by remember { mutableStateOf<String?>(null) }
    val sheet = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        when (val auth = access.finish(context, result.data)) {
            is GoogleAuth.Token -> use(auth.token)
            is GoogleAuth.Failed -> problem = auth.why
            is GoogleAuth.NeedsYou -> problem = "Google didn't finish signing in. Try again."
        }
    }
    return GoogleConnect(problem) {
        problem = null
        scope.launch {
            when (val auth = access.authorize(context)) {
                is GoogleAuth.Token -> use(auth.token)
                is GoogleAuth.Failed -> problem = auth.why
                is GoogleAuth.NeedsYou -> runCatching { sheet.launch(IntentSenderRequest.Builder(auth.intent.intentSender).build()) }
                    .onFailure { problem = "Couldn't open Google's sign-in." }
            }
        }
    }
}

@Composable
internal fun ConnectButtons(
    on: Boolean,
    needsReconnect: Boolean,
    name: String,
    refresh: String,
    busy: Boolean,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!on || needsReconnect) Button(onClick = onConnect) { Text(if (needsReconnect) "Reconnect" else "Connect $name") }
        else OutlinedButton(onClick = onRefresh, enabled = !busy) { Text(refresh) }
        if (on) OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
    }
}

/** The one-time part on console.cloud.google.com. The same project covers Gmail and Tasks. */
@Composable
internal fun GoogleSetupSteps(api: String) {
    val context = LocalContext.current
    val sha1 = remember { GoogleAccess.signingSha1(context) }
    SectionLabel("First time only, on a computer")
    PageCard {
        Small("One Google Cloud project covers both Gmail and Google Tasks, so if one is connected, only step 2 is left for the other.")
        NumberedText(1, "On console.cloud.google.com, make a project or open the one you have.")
        NumberedText(2, "APIs & Services → Library → $api → Enable.")
        NumberedText(3, "OAuth consent screen: External, left in Testing, with your own Gmail under Test users.")
        NumberedText(4, "Credentials → Create credentials → OAuth client ID → Android, with these two:")
        CopyLine("Package name", context.packageName)
        if (sha1 != null) CopyLine("SHA-1", sha1)
        NumberedText(5, "Come back and tap Connect. Google says the app isn't verified, because it's your own project. Tap Continue.")
        if (context.packageName.endsWith(".dev")) Small("This is the dev build, which needs its own Android client.", MaterialTheme.colorScheme.error)
    }
}
