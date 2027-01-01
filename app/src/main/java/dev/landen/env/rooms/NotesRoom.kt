package dev.landen.env.rooms

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.settings.rememberReturns
import dev.landen.env.todo.QuickAdd
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Your notes: typed here, spoken after a shake, or "note …" in search. [active] is false while you're in another room. */
@Composable
fun NotesRoom(container: AppContainer, active: Boolean) {
    NotesPage(container.notes, container.keep, active, onKept = { container.uses.add(dev.landen.env.status.Used.Keep) }) { tasks ->
        container.appScope.launch { tasks.forEach { runCatching { container.todos.addManual(it) } } }
    }
}

/** What a strip at the bottom says, and what Undo puts back. */
private class Done(val message: String, val undo: () -> Unit)

/** Everything you can do with a note, from its menu on the page or from inside it. */
internal class NoteActions(
    private val context: Context,
    private val store: NotesStore,
    private val keep: Keep,
    private val onTodos: (List<String>) -> Unit,
    private val onKept: () -> Unit = {},
    private val onDeleted: (Note) -> Unit,
) {
    fun pin(n: Note) = store.pin(n.id, !n.pinned)

    fun delete(n: Note) {
        store.delete(n.id)
        onDeleted(n)
    }

    /** Opens Keep with it. When it's moving there, it stays here until you say it arrived. */
    fun toKeep(text: String, moving: Note? = null) {
        if (!keep.share(text)) return say("Couldn't open Google Keep")
        onKept()
        if (moving != null) store.moving(moving.id, true)
    }

    fun getKeep() = keep.openStore()

    fun toTodo(n: Note) {
        val tasks = NoteText.todos(n.text)
        if (tasks.isEmpty()) return say("Everything in it is ticked")
        onTodos(tasks)
        say(if (tasks.size == 1) "Added to To-do: ${tasks.single()}" else "Added ${tasks.size} to-dos")
    }

    fun copy(n: Note) {
        runCatching { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Note", n.text)) }
    }

    fun share(n: Note) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, n.text)
        runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

/** The room itself. A note you tap opens in place of the page; Back closes it. */
@Composable
internal fun NotesPage(store: NotesStore, keep: Keep, active: Boolean = true, onKept: () -> Unit = {}, onTodos: (List<String>) -> Unit = {}) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val all by store.notes.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    val hasKeep = remember(returns) { keep.installed() }
    /** The open note, [NEW_NOTE] for one you're starting, null for the page. */
    var open by remember { mutableStateOf<Long?>(null) }
    var trash by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<Done?>(null) }
    val grid = rememberLazyStaggeredGridState()

    LaunchedEffect(done) { if (done != null) { delay(8_000); done = null } }
    val act = remember(context, store, keep) {
        NoteActions(context, store, keep, onTodos, onKept) { n ->
            open = null
            done = Done("Note deleted") { store.restore(n.id) }
        }
    }
    BackHandler(enabled = active && (open != null || trash || query != null)) {
        when {
            open != null -> open = null
            trash -> trash = false
            else -> query = null
        }
    }

    AnimatedContent(
        targetState = open to trash,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
        label = "notes",
    ) { (id, bin) ->
        when {
            id != null -> NoteEditor(store, id, hasKeep, act, onClose = { open = null })
            bin -> Trash(all.inTrash(), store, onBack = { trash = false })
            else -> EnvPanel(
                title = "Notes",
                onBack = null,
                modifier = Modifier.imePadding(),
                actions = {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { open = NEW_NOTE }) { Icon(Icons.Filled.Edit, contentDescription = "New note") }
                    IconButton(onClick = { query = if (query == null) "" else null }) { Icon(Icons.Filled.Search, contentDescription = "Search notes") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(if (hasKeep) "Open Google Keep" else "Get Google Keep") }, onClick = { menu = false; if (hasKeep) keep.open() else keep.openStore() })
                            DropdownMenuItem(text = { Text("Recently deleted") }, onClick = { menu = false; trash = true })
                        }
                    }
                },
                bottomBar = {
                    Column {
                        done?.let { d -> Strip(d.message, onUndo = { d.undo(); done = null }, onHide = { done = null }) }
                        QuickAdd("Write a note", singleLine = false) {
                            haptics.confirm()
                            query = null
                            store.add(it)
                        }
                    }
                },
            ) {
                query?.let { q -> SearchBox(q, onChange = { query = it }, onClose = { query = null }) }
                Pages(all.onPage(), query.orEmpty(), hasKeep, act, grid, Modifier.weight(1f), onOpen = { open = it.id }) { n, arrived ->
                    if (arrived) {
                        store.delete(n.id)
                        done = Done("Moved to Keep") { store.restore(n.id) }
                    } else store.moving(n.id, false)
                }
            }
        }
    }
    // A new note goes on top, so go there to see it.
    val newest = all.maxOfOrNull { it.id }
    LaunchedEffect(newest) { if (open == null) grid.scrollToItem(0) }
}

internal const val NEW_NOTE = 0L

@Composable
private fun Pages(
    notes: List<Note>,
    query: String,
    hasKeep: Boolean,
    act: NoteActions,
    grid: LazyStaggeredGridState,
    modifier: Modifier,
    onOpen: (Note) -> Unit,
    onArrived: (Note, Boolean) -> Unit,
) {
    val shown = notes.matching(query)
    if (notes.isEmpty()) return EmptyState(Icons.Filled.Edit, "Nothing written down yet", "Type a note below, or shake and say \"make a note\".", modifier)
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = grid,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalItemSpacing = 8.dp,
    ) {
        items(notes.filter { it.moving }, key = { "moving-${it.id}" }, span = { StaggeredGridItemSpan.FullLine }) { n -> Arrived(n) { onArrived(n, it) } }
        if (shown.isEmpty()) item(key = "none", span = StaggeredGridItemSpan.FullLine) {
            Text("No note with \"${query.trim()}\"", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
        }
        items(shown, key = { it.id }) { n -> NoteCard(n, hasKeep, act, Modifier.animateItem(), onOpen = { onOpen(n) }) }
    }
}

/** Keep can't tell us whether it saved a note, so you do, and only then does it leave this page. */
@Composable
internal fun Arrived(n: Note, onAnswer: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    EnvCard(color = scheme.secondaryContainer) {
        Text("Is it in Google Keep now?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = scheme.onSecondaryContainer)
        Text(NoteText.title(n.text), style = MaterialTheme.typography.bodyMedium, color = scheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { onAnswer(true) }) { Text("Yes, remove it here") }
            TextButton(onClick = { onAnswer(false) }) { Text("Keep it here", color = scheme.onSecondaryContainer) }
        }
    }
}

@Composable
private fun NoteCard(n: Note, hasKeep: Boolean, act: NoteActions, modifier: Modifier, onOpen: () -> Unit) {
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val (title, body) = remember(n.text) { headAndBody(n.text) }
    Box(modifier) {
        EnvCard(onClick = onOpen, onLongClick = { haptics.longPress(); menu = true }, contentPadding = PaddingValues(14.dp)) {
            if (title != null || n.pinned) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title ?: "Pinned", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (title != null) scheme.onSurface else scheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (n.pinned) Icon(EnvIcons.Pin, contentDescription = "Pinned", tint = scheme.primary, modifier = Modifier.size(18.dp))
            }
            if (body.isNotEmpty()) Text(
                styled(body, scheme.onSurfaceVariant),
                style = MaterialTheme.typography.bodyMedium,
                color = if (title != null) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 9,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (title != null || n.pinned) 4.dp else 0.dp),
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            fun pick(block: () -> Unit): () -> Unit = { menu = false; block() }
            DropdownMenuItem(text = { Text(if (n.pinned) "Unpin" else "Pin to the top") }, onClick = pick { act.pin(n) })
            KeepItems(n, hasKeep, act) { menu = false }
            DropdownMenuItem(text = { Text("Add to To-do") }, onClick = pick { act.toTodo(n) })
            DropdownMenuItem(text = { Text("Copy") }, onClick = pick { act.copy(n) })
            DropdownMenuItem(text = { Text("Delete") }, onClick = pick { act.delete(n) })
        }
    }
}

/** The ways into Google Keep: a copy, or the note itself. One too long for Keep goes over in parts, and stays. */
@Composable
internal fun KeepItems(n: Note, hasKeep: Boolean, act: NoteActions, onPicked: () -> Unit) {
    if (!hasKeep) return DropdownMenuItem(text = { Text("Get Google Keep") }, onClick = { onPicked(); act.getKeep() })
    val parts = remember(n.text) { Keep.parts(n.text) }
    if (parts.size == 1) {
        DropdownMenuItem(text = { Text("Add to Keep") }, onClick = { onPicked(); act.toKeep(n.text) })
        DropdownMenuItem(text = { Text("Move to Keep") }, onClick = { onPicked(); act.toKeep(n.text, moving = n) })
    } else parts.forEachIndexed { i, part ->
        DropdownMenuItem(text = { Text("Add part ${i + 1} of ${parts.size} to Keep") }, onClick = { onPicked(); act.toKeep(part) })
    }
}

/** A first line with more under it reads as a title. */
internal fun headAndBody(text: String): Pair<String?, String> {
    val t = text.trim()
    val first = t.substringBefore('\n')
    val rest = t.substringAfter('\n', "").trim('\n')
    return if (rest.isBlank() || NoteText.isList(first)) null to t else first.trim() to rest
}

/** Ticked lines are crossed out. */
internal fun styled(text: String, faded: Color): AnnotatedString = buildAnnotatedString {
    text.split('\n').forEachIndexed { i, line ->
        if (i > 0) append('\n')
        if (line.startsWith(NoteText.DONE)) {
            append(NoteText.DONE)
            withStyle(SpanStyle(color = faded, textDecoration = TextDecoration.LineThrough)) { append(line.drop(2)) }
        } else append(line)
    }
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search notes") },
        trailingIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close search") } },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).focusRequester(focus),
    )
}

@Composable
internal fun Strip(message: String, onUndo: () -> Unit, onHide: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(scheme.inverseSurface).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.inverseOnSurface, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo) { Text("Undo", color = scheme.inversePrimary, fontWeight = FontWeight.SemiBold) }
        IconButton(onClick = onHide) { Icon(Icons.Filled.Close, contentDescription = "Hide", tint = scheme.inverseOnSurface) }
    }
}

@Composable
private fun Trash(notes: List<Note>, store: NotesStore, onBack: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    EnvPanel(
        title = "Recently deleted",
        subtitle = "Gone for good after ${NotesStore.KEEP_DELETED_DAYS} days",
        onBack = null,
        actions = {
            if (notes.isNotEmpty()) TextButton(onClick = { asking = true }) { Text("Empty") }
            TextButton(onClick = onBack) { Text("Done") }
        },
    ) {
        if (notes.isEmpty()) EmptyState(Icons.Filled.Delete, "Nothing here", "Notes you delete wait here for a while.")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(notes, key = { it.id }) { n ->
                EnvCard {
                    Text(n.text.trim(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { store.restore(n.id) }) { Text("Put it back") }
                        TextButton(onClick = { store.forget(n.id) }) { Text("Delete for good") }
                    }
                }
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete these for good?") },
            text = { Text(if (notes.size == 1) "The note goes and can't come back." else "All ${notes.size} notes go and can't come back.") },
            confirmButton = { TextButton(onClick = { asking = false; store.emptyTrash() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}
