package dev.landen.env.todo

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.RowShape
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.overPicture
import dev.landen.env.data.TodoEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private val Overdue = Color(0xFFFF8A80)

/**
 * To-do: Suggested (keep or drop), Active by due date and Done folded away, with the quick-add
 * box pinned to the bottom where your thumb is. Tap a to-do for details and where it came from.
 * One side of the Plans room; the calendar is the other.
 */
@Composable
fun TodoScreen(
    viewModel: TodoViewModel,
    onClose: () -> Unit,
    onOpenFeedback: () -> Unit = {},
    /** M14: "Offline copy from 2:10 PM" when Google Tasks couldn't be reached. Null when it's fine or not connected. */
    syncNote: String? = null,
    onSyncNow: () -> Unit = {},
    /** Sits right under the title: the switch to the calendar. */
    header: @Composable () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openId by remember { mutableStateOf<Long?>(null) }
    var dateFor by remember { mutableStateOf<TodoEntity?>(null) }
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val is24h = remember { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    fun due(t: TodoEntity) = TodoFormat.due(t.dueAt, t.hasTime, now, zone, is24h)

    val subtitle = buildList {
        if (state.active.isNotEmpty()) add("${state.active.size} to do")
        val overdue = state.active.count { TodoFormat.isOverdue(it.dueAt, now) }
        if (overdue > 0) add("$overdue overdue")
        if (state.suggested.isNotEmpty()) add("${state.suggested.size} suggested")
    }.joinToString(" · ").ifEmpty { null }

    EnvPanel(
        title = "To-do",
        onBack = onClose,
        modifier = Modifier.imePadding(),
        subtitle = subtitle,
        actions = {
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (state.showDone) "Hide done" else "Show done") },
                        onClick = { menuOpen = false; viewModel.toggleDone() },
                    )
                    DropdownMenuItem(
                        text = { Text("Send feedback") },
                        leadingIcon = { Icon(EnvIcons.Feedback, contentDescription = null) },
                        onClick = { menuOpen = false; onOpenFeedback() },
                    )
                }
            }
        },
        bottomBar = { QuickAdd("Add a to-do, like \"essay tue 5pm\"", onAdd = { haptics.confirm(); viewModel.add(it) }) },
    ) {
        header()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
            state.error?.let { e -> item("error") { Notice(e, tone = Tone.Error) } }
            syncNote?.let { n -> item("sync") { Notice(n, tone = Tone.Warning, action = "Try now", onAction = onSyncNow) } }
            if (state.paused) {
                item("paused") {
                    Notice(
                        "Safe mode is on after repeated crashes, so new suggestions are paused. Your list still works.",
                        tone = Tone.Warning,
                        action = "Turn everything back on",
                        onAction = viewModel::resumeFromSafeMode,
                    )
                }
            }
            if (state.loaded && state.suggested.isEmpty() && state.active.isEmpty() && state.done.isEmpty()) {
                item("empty") {
                    EmptyState(
                        icon = Icons.Filled.Check,
                        title = "Nothing to do",
                        body = "Type below to add one. \"buy batteries friday\" sets the date for you. " +
                            "Tasks spotted in your notifications show up here to keep or drop.",
                    )
                }
            }
            if (state.suggested.isNotEmpty()) {
                item("sug-h") { SectionLabel("Suggested", trailing = "${state.suggested.size} to check") }
                items(state.suggested, key = { "s${it.id}" }) { t ->
                    SuggestionCard(
                        t, due(t), state.appLabels[t.sourcePackage],
                        onAccept = { haptics.confirm(); viewModel.accept(t) },
                        onDismiss = { haptics.tick(); viewModel.dismiss(t) },
                        onDate = { dateFor = t },
                        onOpen = { openId = t.id },
                    )
                }
            }
            if (state.active.isNotEmpty()) {
                item("act-h") { SectionLabel("Active") }
                items(state.active, key = { "a${it.id}" }) { t ->
                    TodoRow(
                        t, due(t), TodoFormat.isOverdue(t.dueAt, now), done = false,
                        onCheck = { haptics.confirm(); viewModel.setDone(t, true) },
                        onOpen = { openId = t.id },
                    )
                }
            }
            if (state.done.isNotEmpty()) {
                item("done-h") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Dimens.Touch)
                            .clickable { viewModel.toggleDone() }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Done · ${state.done.size}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Icon(
                            if (state.showDone) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (state.showDone) "Hide done" else "Show done",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.showDone) {
                    items(state.done, key = { "d${it.id}" }) { t ->
                        TodoRow(t, due(t), false, done = true, onCheck = { haptics.tick(); viewModel.setDone(t, false) }, onOpen = { openId = t.id })
                    }
                }
            }
        }
    }

    val open = openId?.let { id -> (state.suggested + state.active + state.done).firstOrNull { it.id == id } }
    if (open != null) {
        TodoDetail(
            todo = open,
            due = due(open),
            appLabel = state.appLabels[open.sourcePackage],
            viewModel = viewModel,
            onChangeDate = { dateFor = open },
            onClose = { openId = null },
        )
    }
    dateFor?.let { t ->
        DueDatePicker(
            initial = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() },
            onPick = { d -> viewModel.setDate(t, d); dateFor = null },
            onDismiss = { dateFor = null },
        )
    }
}

/** The box pinned to the bottom of To-do and Notes. */
@Composable
internal fun QuickAdd(placeholder: String, singleLine: Boolean = true, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun submit() {
        if (text.isNotBlank()) onAdd(text.trim())
        text = ""
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer.overPicture(), tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = text,
                onValueChange = { text = it },
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 6,
                placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                shape = RoundedCornerShape(28.dp),
                textStyle = MaterialTheme.typography.bodyLarge,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(onClick = { submit() }, enabled = text.isNotBlank(), modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Add, contentDescription = "Add")
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    t: TodoEntity,
    due: String?,
    appLabel: String?,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    onDate: () -> Unit,
    onOpen: () -> Unit,
) {
    EnvCard(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        onClick = onOpen,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
    ) {
        Text(t.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val bits = listOfNotNull(
            due ?: "No date",
            t.datePhrase?.let { "from \"$it\"" },
            appLabel?.let { "via $it" },
        )
        Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onAccept) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Keep")
            }
            OutlinedButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Drop")
            }
            TextButton(onClick = onDate) { Text(if (t.dueAt == null) "Set date" else "Date") }
        }
    }
}

@Composable
private fun TodoRow(t: TodoEntity, due: String?, overdue: Boolean, done: Boolean, onCheck: () -> Unit, onOpen: () -> Unit) {
    EnvCard(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
        onClick = onOpen,
        shape = RowShape,
        color = (if (done) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh).overPicture(),
        contentPadding = PaddingValues(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = done, onCheckedChange = { onCheck() })
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    t.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                if (due != null && !done) {
                    Text(
                        due,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (overdue) FontWeight.Medium else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoDetail(
    todo: TodoEntity,
    due: String?,
    appLabel: String?,
    viewModel: TodoViewModel,
    onChangeDate: () -> Unit,
    onClose: () -> Unit,
) {
    val source by viewModel.source.collectAsStateWithLifecycle()
    LaunchedEffect(todo.id) { viewModel.loadSource(todo) }
    var title by remember(todo.id) { mutableStateOf(todo.title) }
    AlertDialog(
        onDismissRequest = {
            if (title != todo.title) viewModel.rename(todo, title)
            onClose()
        },
        confirmButton = {
            TextButton(onClick = {
                if (title != todo.title) viewModel.rename(todo, title)
                onClose()
            }) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.delete(todo); onClose() }) { Text("Delete", color = Overdue) }
        },
        title = { Text("To-do") },
        text = {
            Column {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                Spacer(Modifier.height(10.dp))
                Text("Due: ${due ?: "no date"}" + (todo.datePhrase?.let { " (read from \"$it\")" } ?: ""), fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onChangeDate) { Text("Change date") }
                    if (todo.dueAt != null) TextButton(onClick = { viewModel.setDate(todo, null) }) { Text("Clear date") }
                }
                when (todo.status) {
                    TodoRepository.STATUS_SUGGESTED -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.accept(todo); onClose() }) { Text("✓ Keep") }
                        OutlinedButton(onClick = { viewModel.dismiss(todo); onClose() }) { Text("✕ Drop") }
                    }
                    TodoRepository.STATUS_ACTIVE -> OutlinedButton(onClick = { viewModel.setDone(todo, true); onClose() }) { Text("Mark done") }
                    TodoRepository.STATUS_DONE -> OutlinedButton(onClick = { viewModel.setDone(todo, false); onClose() }) { Text("Not done yet") }
                }
                if (todo.sourcePackage != null) {
                    Spacer(Modifier.height(12.dp))
                    val from = when (todo.origin) {
                        TodoRepository.ORIGIN_CANVAS -> "Added from Canvas"
                        TodoRepository.ORIGIN_SUGGESTED -> "Spotted in ${appLabel ?: "a notification"}"
                        else -> "Added from ${appLabel ?: "the Feed"}"
                    }
                    Text(from, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    source?.let { s ->
                        when {
                            s.quiet -> Text("(quiet app: message not shown)", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            s.item == null -> Text("The original message is gone (the Feed keeps 30 days).", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> s.messages.forEach { m ->
                                Text("${m.sender}: ${m.text}", fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    TextButton(onClick = { viewModel.openSource(todo) }) { Text("Open in ${appLabel ?: "app"}") }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DueDatePicker(initial: LocalDate?, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val ms = state.selectedDateMillis
                onPick(ms?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() })
            }) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state = state) }
}
