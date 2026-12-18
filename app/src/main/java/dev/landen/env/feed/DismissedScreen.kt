package dev.landen.env.feed

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember

/** Rows you dismissed, and rows whose originals were cleared from the shade. Restore puts them back. */
@Composable
fun DismissedScreen(container: AppContainer, onBack: () -> Unit) {
    val flow = remember { kotlinx.coroutines.flow.flow { emitAll(container.database().feed().observeDismissed()) }.catch { emit(emptyList()) } }
    val items by flow.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    SubScreen("Recently dismissed", onBack) {
        if (items.isEmpty()) {
            Text("Nothing dismissed yet.", modifier = Modifier.padding(20.dp))
        }
        LazyColumn {
            items(items, key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val note = buildString {
                            append(item.appLabel)
                            item.dismissedAt?.let { append(" · ").append(shortTime(it)) }
                            if (item.originalCleared) append(" · original cleared")
                        }
                        Text(note, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { runCatching { container.database().feed().restore(item.id) } } }) {
                        Text("Restore")
                    }
                }
            }
        }
    }
}
