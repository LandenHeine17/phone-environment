package dev.landen.env.modes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import kotlinx.coroutines.flow.catch

/** List of modes. Higher priority wins when two match. */
@Composable
fun ModesScreen(container: AppContainer, onBack: () -> Unit, onEdit: (Long?) -> Unit) {
    val modes by remember { container.modeRepository.observeModes().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val rules by remember { container.modeRepository.observeRules().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val active by container.modes.active.collectAsStateWithLifecycle()
    val dbDown by container.dbHolder.unavailable.collectAsStateWithLifecycle()

    SubScreen("Modes", onBack) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            item {
                Text(
                    "Modes change your pinned apps, Home cards and which Feed sections show. The highest priority mode with a matching rule wins; Normal is on when none do. Tap one to edit its rules.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (dbDown) Text("Modes can't load right now (storage problem). Home still works.", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
            }
            items(modes.sortedWith(compareByDescending<Mode> { it.priority }.thenBy { it.sortOrder }), key = { it.id }) { m ->
                val mine = rules.filter { it.modeId == m.id }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onEdit(m.id) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(m.accent)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.name + if (active.mode.id == m.id) "  · on now" else "", style = MaterialTheme.typography.titleMedium)
                        val summary = when {
                            m.isDefault -> "Fallback when nothing else matches"
                            mine.isEmpty() -> "No rules yet, so it only turns on when you pick it"
                            else -> mine.joinToString(" · ") { ModeEngine.describe(it) + if (it.enabled) "" else " (off)" }
                        }
                        Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (!m.isDefault) Text("P${m.priority}", style = MaterialTheme.typography.labelMedium)
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { onEdit(null) }, modifier = Modifier.fillMaxWidth(), enabled = !dbDown) { Text("New mode") }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
