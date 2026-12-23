package dev.landen.env.rooms

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.settings.rememberReturns
import dev.landen.env.todo.QuickAdd

/**
 * Notes, in Google Keep: Keep's own widget to read them, and a box at the bottom that opens Keep with
 * what you typed. Anything that hasn't been to Keep, and the page you wrote here before, waits on top.
 */
@Composable
fun NotesRoom(container: AppContainer) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val haptics = rememberHaptics()
    val page by container.notes.text.collectAsStateWithLifecycle()
    val out by container.notes.out.collectAsStateWithLifecycle()
    val pending by container.widgets.pending.collectAsStateWithLifecycle()
    val ready by container.widgets.ready.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    val hasKeep = remember(returns) { container.keep.installed() }
    var widget by remember { mutableIntStateOf(container.notes.widgetId) }
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    fun place(id: Int) {
        val old = widget
        container.notes.widgetId = id
        widget = id
        if (old != 0 && old != id) container.widgets.delete(old)
    }

    // Android's "Allow Phone Env to create widgets?" dialog, then Keep's widget goes in the room.
    val bind = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        activity?.let { container.widgets.onBindResult(it, result.resultCode == Activity.RESULT_OK) }
    }
    LaunchedEffect(pending) {
        val p = pending
        if (p != null && p.needsBind && p.spot == Widgets.Spot.Notes) {
            runCatching { bind.launch(container.widgets.bindIntent(p)) }.onFailure { container.widgets.cancelPending() }
        }
    }
    LaunchedEffect(ready) {
        val r = ready?.takeIf { it.spot == Widgets.Spot.Notes } ?: return@LaunchedEffect
        place(r.id)
        container.widgets.takeReady()
    }
    // Keep was uninstalled, or Android forgot the widget: back to the button.
    val alive = remember(widget, returns) { widget != 0 && container.widgets.info(widget) != null }

    EnvPanel(
        title = "Notes",
        subtitle = "In Google Keep",
        onBack = null,
        modifier = Modifier.imePadding(),
        actions = {
            if (hasKeep) {
                TextButton(onClick = { container.keep.open() }) { Text("Open Keep") }
                if (alive) {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Use another Keep widget") }, onClick = { menu = false; picking = true })
                        DropdownMenuItem(text = { Text("Take the widget away") }, onClick = { menu = false; place(0) })
                    }
                }
            }
        },
        bottomBar = {
            QuickAdd(if (hasKeep) "Add a note to Keep" else "Write a note", singleLine = false) {
                haptics.confirm()
                container.keep.add(it)
            }
        },
    ) {
        // The widget gets what's left; without one, this has the whole room.
        Column((if (alive) Modifier.heightIn(max = 340.dp) else Modifier.weight(1f)).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (!hasKeep) {
                Notice(
                    "What you write here waits on this phone until Google Keep is installed.",
                    title = "Google Keep isn't on this phone",
                    tone = Tone.Warning,
                    action = "Get Google Keep",
                    onAction = { container.keep.openStore() },
                )
            }
            NotesWaiting(out, hasKeep, onSend = { container.keep.send(it) }, onRemove = { container.notes.remove(it.id) })
            if (page.isNotBlank()) OldPage(page, hasKeep, onSend = { container.keep.share(it) }, onDelete = { container.notes.set("") })
            if (hasKeep && !alive) {
                EmptyState(
                    Icons.Filled.Edit,
                    "Your Keep notes can show here",
                    "This uses Keep's own widget. Android asks once if Phone Env may show it.",
                )
                FilledTonalButton(onClick = { picking = true }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp)) { Text("Show my Keep notes") }
            }
        }
        if (alive) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                WidgetCell(container, widget, maxWidth, maxHeight)
            }
        }
    }

    if (picking) {
        WidgetPicker(container, title = "Which Keep widget?", only = Keep.PACKAGE, onDismiss = { picking = false }) { info ->
            picking = false
            activity?.let { container.widgets.pick(it, info, Widgets.Spot.Notes) }
        }
    }
}

/** Notes that haven't been to Keep, and (folded away) the last few that have. */
@Composable
internal fun NotesWaiting(out: List<NoteOut>, hasKeep: Boolean, onSend: (NoteOut) -> Unit, onRemove: (NoteOut) -> Unit) {
    val waiting = out.filter { !it.handed }
    val sent = out.filter { it.handed }
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Line(n: NoteOut, send: String) {
        EnvCard(Modifier.padding(horizontal = 12.dp, vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { onRemove(n) }) { Icon(Icons.Filled.Close, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (hasKeep) OutlinedButton(onClick = { onSend(n) }) { Text(send) }
        }
    }

    if (waiting.isNotEmpty()) {
        Heading("Not in Keep yet")
        waiting.forEach { Line(it, "Send to Keep") }
    }
    if (sent.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.Touch).clickable { open = !open }.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Opened in Keep lately · ${sent.size}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (open) "Hide" else "Show",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) {
            Text(
                "Copies kept here in case one didn't get saved in Keep.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            sent.forEach { Line(it, "Send again") }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelLarge,
    fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
)

/** The page this room used to be. It stays until you delete it. */
@Composable
internal fun OldPage(text: String, hasKeep: Boolean, onSend: (String) -> Unit, onDelete: () -> Unit) {
    val parts = remember(text) { Keep.parts(text) }
    var sent by remember(text) { mutableStateOf(emptySet<Int>()) }
    var whole by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    Heading("Your old notes page")
    EnvCard(Modifier.padding(horizontal = 12.dp, vertical = 3.dp), onClick = { whole = !whole }) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = if (whole) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        if (sent.size == parts.size) {
            Text("Check that it's in Keep, then you can delete this copy.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasKeep) parts.forEachIndexed { i, part ->
                OutlinedButton(onClick = { onSend(part); sent = sent + i }) { Text(if (parts.size == 1) "Send to Keep" else "Send part ${i + 1} of ${parts.size}") }
            }
            TextButton(onClick = { asking = true }) { Text("Delete") }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete your old notes page?") },
            text = { Text("It's only on this phone. If you still want it, send it to Keep first.") },
            confirmButton = { TextButton(onClick = { asking = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}
