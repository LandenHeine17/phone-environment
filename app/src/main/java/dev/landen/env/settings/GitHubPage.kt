package dev.landen.env.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.BuildConfig
import dev.landen.env.core.AppContainer
import dev.landen.env.feedback.GitHubSender
import kotlinx.coroutines.launch

/** A key of yours, so feedback notes go to GitHub from the app with their pictures. */
@Composable
internal fun GitHubPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val login by c.github.login.collectAsStateWithLifecycle()
    // Not kept when Android closes the page: a key shouldn't lie around in saved state.
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val repo = BuildConfig.UPDATE_REPO.substringAfter('/')

    Page(SettingsPage.GitHub.title, onBack) {
        PageCard {
            Text(login ?: "Off", style = MaterialTheme.typography.titleMedium)
            Text(
                "With a key, Send in Feedback makes the issue right from the app, pictures included. It asks you first, every time. " +
                    "Without one, notes still open as a page on GitHub, but pictures can't go along.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (login != null) OutlinedButton(onClick = { c.github.disconnect() }) { Text("Forget the key") }
        }
        if (login == null) PageCard {
            NumberedText(1, "Open GitHub's new key page. The name and what it may do are filled in: Contents and Issues, Read and write.")
            OutlinedButton(onClick = { context.startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(GitHubSender.newKeyPage(BuildConfig.UPDATE_REPO)))) }) { Text("Open GitHub") }
            NumberedText(2, "Under Repository access, choose Only select repositories and pick $repo.")
            NumberedText(3, "Press Generate token, copy it and paste it here.")
            OutlinedTextField(
                key, { key = it }, Modifier.fillMaxWidth(),
                label = { Text("GitHub key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            Button(
                enabled = !busy && key.isNotBlank(),
                onClick = {
                    busy = true
                    problem = null
                    scope.launch {
                        problem = c.github.connect(key)
                        busy = false
                        if (problem == null) key = ""
                    }
                },
            ) { Text(if (busy) "Checking…" else "Save the key") }
            problem?.let { Small(it, MaterialTheme.colorScheme.error) }
            Small("The key is locked with your phone's own hardware, stays out of backups and only ever goes to GitHub. It works for a year.")
        }
    }
}
