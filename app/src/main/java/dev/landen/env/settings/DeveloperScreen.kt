package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import kotlinx.coroutines.launch

/** Raw log, sample injector, and the "delete everything" button. */
@Composable
fun DeveloperScreen(container: AppContainer, onBack: () -> Unit, onOpenRawLog: () -> Unit, onOpenInjector: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val h = container.health

    SubScreen("Developer", onBack) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                "Listener: " + if (h.isConnected) "connected" else "not connected",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Last notification seen: " + if (h.lastPost == 0L) "never" else feedTime(h.lastPost), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onOpenRawLog, modifier = Modifier.fillMaxWidth()) { Text("Raw notification log") }
            OutlinedButton(onClick = onOpenInjector, modifier = Modifier.fillMaxWidth()) { Text("Inject sample notifications") }
            OutlinedButton(onClick = {
                scope.launch {
                    container.feedRepository.clearSamples()
                    status = "Samples cleared"
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Clear samples from the Feed") }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete all saved notifications") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete everything?") },
            text = { Text("Clears the Feed, the dismissed list and the raw log. Your settings stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        container.feedRepository.purgeAll()
                        status = "Deleted"
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

private fun feedTime(millis: Long): String = dev.landen.env.feed.shortTime(millis, System.currentTimeMillis())
