package dev.landen.env.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.landen.env.core.AppContainer
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.handle.FeedTile

/**
 * Setup's "Feed as your notification panel" part. Android doesn't let an app replace Samsung's
 * panel, so this gets as close as it allows: keep the two in sync, a handle to pull the Feed down
 * from any app, a Feed tile inside Samsung's panel, and (only if you turn it on) hiding everything
 * from Samsung's panel.
 */
@Composable
internal fun FeedPanelSection(
    container: AppContainer,
    settings: EnvSettings,
    overlay: Boolean,
    snoozed: Boolean,
    tick: Int,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val tileAdded = FeedTile.isAdded(context)
    var tileMessage by remember { mutableStateOf<String?>(null) }
    val ready = listOf(settings.shadeSync, settings.feedHandle && overlay, tileAdded)

    SectionLabel("Feed as your notification panel", trailing = "${ready.count { it }} of ${ready.size} on")
    Text(
        "Samsung doesn't let another app replace its panel, so these get the Feed as close as Android allows.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )

    // --- Sync ---
    Extra(
        icon = EnvIcons.Inbox,
        title = "Stay in sync with Samsung's panel",
        status = if (settings.shadeSync) "On" else "Off",
        on = settings.shadeSync,
    ) {
        Text(
            "Clear, tap or read a notification in Samsung's panel (or in the app itself) and its card leaves the Feed. " +
                "Swipe away, open or clear a card in the Feed and it leaves Samsung's panel. " +
                "If the app posts it again, it's back in both. Cleared cards wait under Recently dismissed.",
            style = MaterialTheme.typography.bodyMedium,
        )
        SwitchLine("Keep them in sync", settings.shadeSync) { on -> container.settings.update { it.copy(shadeSync = on) } }
    }

    // --- Handle ---
    Extra(
        icon = EnvIcons.Swipe,
        title = "Pull the Feed down from any app",
        status = when {
            !settings.feedHandle -> "Off"
            !overlay -> "Needs a permission"
            snoozed -> "Hidden for now"
            settings.feedHandleTop -> "On, across the top"
            else -> "On, on the side"
        },
        on = settings.feedHandle && overlay,
    ) {
        Text(
            "A small handle just under the status bar. Pull it down (or tap it) inside any app and the Feed slides over it; " +
                "tap outside to go back. Samsung's own pull-down from the very top still works. " +
                "Long-press the handle to hide it for an hour. It hides on the lock screen and inside Phone Env.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Step(1, "Allow \"Display over other apps\" for Phone Env.", done = overlay) {
            context.startSafely(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                SystemChecks.appInfoIntent(context),
            )
        }
        SwitchLine("2. Turn the handle on", settings.feedHandle, enabled = overlay || settings.feedHandle) { on ->
            container.settings.update { it.copy(feedHandle = on) }
            container.edgeHandle.sync()
        }
        if (settings.feedHandle) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Where", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
                FilterChip(selected = settings.feedHandleTop, onClick = { container.settings.update { it.copy(feedHandleTop = true) } }, label = { Text("Top") })
                FilterChip(selected = !settings.feedHandleTop, onClick = { container.settings.update { it.copy(feedHandleTop = false) } }, label = { Text("Side edge") })
            }
            if (settings.feedHandleTop) {
                Text("Across the top (middle stays clear of most back buttons and menus)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                var x by remember(settings.feedHandleX) { mutableStateOf(settings.feedHandleX) }
                Slider(
                    value = x,
                    onValueChange = { x = it },
                    onValueChangeFinished = { container.settings.update { s -> s.copy(feedHandleX = x) } },
                    valueRange = 0f..1f,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Side", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
                    FilterChip(selected = !settings.feedHandleRight, onClick = { container.settings.update { it.copy(feedHandleRight = false) } }, label = { Text("Left") })
                    FilterChip(selected = settings.feedHandleRight, onClick = { container.settings.update { it.copy(feedHandleRight = true) } }, label = { Text("Right") })
                }
                Text("Height on the screen", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                var y by remember(settings.feedHandleY) { mutableStateOf(settings.feedHandleY) }
                Slider(
                    value = y,
                    onValueChange = { y = it },
                    onValueChangeFinished = { container.settings.update { s -> s.copy(feedHandleY = y) } },
                    valueRange = 0.05f..0.7f,
                )
            }
            if (snoozed) TextButton(onClick = { container.edgeHandle.unsnooze(); onChanged() }) { Text("Show it again now") }
        }
    }

    // --- Quick panel tile ---
    Extra(
        icon = EnvIcons.Bolt,
        title = "Feed tile in Samsung's panel",
        status = if (tileAdded) "Added" else "Not added",
        on = tileAdded,
    ) {
        Text(
            "For when you pull Samsung's panel down out of habit: the Feed tile is one tap away. " +
                "Put it in the first row so it shows without pulling down twice.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = {
            tileMessage = null
            FeedTile.requestAdd(context) { msg -> tileMessage = msg; onChanged() }
        }) { Text(if (tileAdded) "Add it again" else "Add the Feed tile") }
        tileMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        Text("Or by hand:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
        NumberedText(1, "Pull Samsung's panel all the way down (two swipes).")
        NumberedText(2, "Tap the pencil (Edit) at the top.")
        NumberedText(3, "Drag the Feed tile into the first row, then tap Done.")
    }

    // --- Hide everything (opt-in) ---
    val hideAll = settings.takeoverEnabled && settings.takeoverAllApps
    Extra(
        icon = Icons.Filled.Lock,
        title = "Hide everything from Samsung's panel",
        status = if (hideAll) "On" else "Off (optional)",
        on = hideAll,
    ) {
        Text(
            "Off unless you turn it on. When it's on, Phone Env clears each notification from Samsung's panel right after it's saved to the Feed, for every app.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Before you turn it on: the sound and pop-up still happen first. Your lock screen and always-on display will show almost nothing. " +
                "If Phone Env loses notification access or crashes, this turns itself off and new notifications go back to Samsung's panel, " +
                "but ones it already cleared are only in the Feed.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            "It never touches calls, alarms, timers, music, emergency alerts, sign-in codes, system or Samsung apps, or Lock Party.",
            style = MaterialTheme.typography.bodyMedium,
        )
        settings.takeoverOffReason?.takeIf { settings.takeoverAllApps }?.let {
            Text("It turned itself off: $it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        SwitchLine("Hide them from Samsung's panel", hideAll) { on ->
            container.settings.update {
                if (on) it.copy(takeoverEnabled = true, takeoverAllApps = true, takeoverOffReason = null)
                else it.copy(takeoverAllApps = false, takeoverEnabled = it.takeoverEnabled && it.takeoverApps.isNotEmpty())
            }
        }
    }
}

@Composable
private fun SwitchLine(text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
