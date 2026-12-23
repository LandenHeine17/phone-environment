package dev.landen.env.modes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import dev.landen.env.core.ui.rememberHaptics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import kotlinx.coroutines.flow.catch

/** The mode chip on Home opens this: pick a mode by hand, or go back to automatic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModePickerSheet(container: AppContainer, onDismiss: () -> Unit, onEditModes: () -> Unit) {
    val active by container.modes.active.collectAsStateWithLifecycle()
    val modes by remember { container.modeRepository.observeModes().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val safe by container.safeMode.on.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Pick a mode", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 8.dp))
            Text(
                if (safe) "Safe mode is on, so modes are paused." else "${active.mode.name} is on now (${active.reason}).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            PickRow(
                name = "Automatic",
                detail = "Switches by your rules (time, calendar, Wi-Fi, place)",
                color = null,
                selected = !active.manual,
                enabled = !safe,
            ) {
                haptics.confirm()
                container.modes.choose(null)
                onDismiss()
            }
            modes.sortedWith(compareByDescending<Mode> { it.priority }.thenBy { it.sortOrder }).forEach { m ->
                PickRow(
                    name = m.name,
                    detail = ModeSummary.oneLine(m),
                    color = Color(m.accent),
                    selected = active.manual && active.mode.id == m.id,
                    enabled = !safe,
                ) {
                    haptics.confirm()
                    container.modes.choose(m)
                    onDismiss()
                }
            }
            Text(
                "A mode you pick stays until what's matching changes, like a class ending or leaving a Wi-Fi network.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            )
            OutlinedButton(onClick = onEditModes, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit modes") }
        }
    }
}

@Composable
private fun PickRow(name: String, detail: String, color: Color?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = color ?: scheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) tint.copy(alpha = 0.18f) else scheme.surfaceContainerHigh)
            .border(if (selected) 2.dp else 0.dp, if (selected) tint else Color.Transparent, RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (color != null) color else scheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = "On", tint = if (color != null) Color(dev.landen.env.core.theme.Contrast.onColor(color.toArgb())) else scheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            } else if (color == null) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
