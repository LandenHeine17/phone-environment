package dev.landen.env.rooms

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.panelGlow
import dev.landen.env.core.ui.rememberHaptics

/** One note, filling the room. Every letter is saved as you type it, so there's no Save button. */
@Composable
internal fun NoteEditor(store: NotesStore, id: Long, hasKeep: Boolean, act: NoteActions, onClose: () -> Unit) {
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    val all by store.notes.collectAsStateWithLifecycle()
    // A new note gets its place once there's something in it.
    var noteId by remember { mutableLongStateOf(id) }
    val note = all.firstOrNull { it.id == noteId }
    var field by remember { mutableStateOf(store.get(id)?.text.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (id == NEW_NOTE) runCatching { focus.requestFocus() } }
    DisposableEffect(Unit) { onDispose { store.forgetIfBlank(noteId) } }

    fun save(text: String) {
        if (noteId != NEW_NOTE) store.edit(noteId, text)
        else if (text.isNotBlank()) noteId = store.start(text).id
    }

    // What the keyboard thinks is in the note, until it has been shown what really is.
    val behind = remember { arrayOfNulls<NoteText.Edit>(1) }
    SideEffect { behind[0] = null }

    fun change(next: TextFieldValue) {
        val old = NoteText.Edit(field.text, field.selection.start, field.selection.end)
        val raw = NoteText.Edit(next.text, next.selection.start, next.selection.end)
        val typed = behind[0]?.let { NoteText.catchUp(it, old, raw) } ?: raw
        val out = NoteText.typed(old, typed)
        if (typed.text == old.text && out.text != old.text) haptics.tick() // a box was ticked
        behind[0] = if (out == raw) null else raw
        field = if (out == raw) next else TextFieldValue(out.text, TextRange(out.start, out.end))
        if (field.text != old.text) save(field.text)
    }

    Box(Modifier.fillMaxSize().background(panelGlow())) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to your notes") }
                Spacer(Modifier.weight(1f))
                if (note != null) {
                    var keepMenu by remember { mutableStateOf(false) }
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { haptics.tick(); act.pin(note) }) {
                        Icon(if (note.pinned) EnvIcons.Pin else EnvIcons.PinOutline, contentDescription = if (note.pinned) "Unpin" else "Pin to the top", tint = if (note.pinned) scheme.primary else scheme.onSurface)
                    }
                    Box {
                        TextButton(onClick = { keepMenu = true }) { Text("Keep") }
                        DropdownMenu(expanded = keepMenu, onDismissRequest = { keepMenu = false }) { KeepItems(note, hasKeep, act) { keepMenu = false } }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Add to To-do") }, onClick = { menu = false; act.toTodo(note) })
                            DropdownMenuItem(text = { Text("Copy") }, onClick = { menu = false; act.copy(note) })
                            DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; act.share(note) })
                            DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; act.delete(note) })
                        }
                    }
                }
            }
            if (note?.moving == true) Box(Modifier.padding(horizontal = 12.dp)) {
                Arrived(note) { arrived -> if (arrived) act.delete(note) else store.moving(note.id, false) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (field.text.isEmpty()) Text("Write a note", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                BasicTextField(
                    value = field,
                    onValueChange = ::change,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    visualTransformation = remember(scheme.onSurfaceVariant) { VisualTransformation { TransformedText(styled(it.text, scheme.onSurfaceVariant), OffsetMapping.Identity) } },
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp).focusRequester(focus).testTag("note"),
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    haptics.tick()
                    val out = NoteText.toggleList(NoteText.Edit(field.text, field.selection.start, field.selection.end))
                    field = TextFieldValue(out.text, TextRange(out.start, out.end))
                    save(out.text)
                    runCatching { focus.requestFocus() }
                }) {
                    Icon(EnvIcons.Checklist, contentDescription = null)
                    Text("List", modifier = Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.weight(1f))
                if (note != null) Text(edited(note.edited), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

private fun edited(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < DateUtils.MINUTE_IN_MILLIS) "Saved" else "Saved " + DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString().replaceFirstChar { it.lowercase() }
}
