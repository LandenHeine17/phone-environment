package dev.landen.env.todo

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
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
import dev.landen.env.data.TodoEntity
import dev.landen.env.home.swipeGestures
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private val Dim = Color.White.copy(alpha = 0.6f)
private val Faint = Color.White.copy(alpha = 0.4f)
private val CardColor = Color(0xFF1C1C21)
private val CardShape = RoundedCornerShape(16.dp)
private val Overdue = Color(0xFFFF8A80)

/**
 * To-do: quick add at the top, then Suggested (check to keep, X to drop), Active by due date,
 * and Done folded away. Tap a to-do for its details and where it came from.
 * The look is a placeholder: your call.
 */
@Composable
fun TodoScreen(viewModel: TodoViewModel, onClose: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openId by remember { mutableStateOf<Long?>(null) }
    var dateFor by remember { mutableStateOf<TodoEntity?>(null) }
    val context = LocalContext.current
    val is24h = remember { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    fun due(t: TodoEntity) = TodoFormat.due(t.dueAt, t.hasTime, now, zone, is24h)

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .swipeGestures(onSwipeLeft = onClose)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("To-do", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Home") }
        }
        QuickAdd(onAdd = viewModel::add)

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            state.error?.let { e -> item("error") { Note(e) } }
            if (state.paused) {
                item("paused") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(CardShape).background(Color(0xFF5A1F1F)).padding(14.dp)) {
                        Text("Safe mode is on after repeated crashes, so new suggestions are paused. Your list still works.", color = Color.White, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = viewModel::resumeFromSafeMode) { Text("Turn everything back on") }
                    }
                }
            }
            if (state.loaded && state.suggested.isEmpty() && state.active.isEmpty() && state.done.isEmpty()) {
                item("empty") {
                    Text(
                        "Nothing to do. Type above to add one (\"buy batteries friday\" sets the date), " +
                            "or tasks spotted in your notifications show up here to keep or drop.",
                        color = Dim, fontSize = 15.sp, modifier = Modifier.padding(20.dp),
                    )
                }
            }
            if (state.suggested.isNotEmpty()) {
                item("sug-h") { Header("Suggested", "${state.suggested.size} to check") }
                items(state.suggested, key = { "s${it.id}" }) { t ->
                    SuggestionCard(
                        t, due(t), state.appLabels[t.sourcePackage],
                        onAccept = { viewModel.accept(t) },
                        onDismiss = { viewModel.dismiss(t) },
                        onDate = { dateFor = t },
                        onOpen = { openId = t.id },
                    )
                }
            }
            if (state.active.isNotEmpty()) {
                item("act-h") { Header("Active", null) }
                items(state.active, key = { "a${it.id}" }) { t ->
                    TodoRow(t, due(t), TodoFormat.isOverdue(t.dueAt, now), done = false, onCheck = { viewModel.setDone(t, true) }, onOpen = { openId = t.id })
                }
            }
            if (state.done.isNotEmpty()) {
                item("done-h") {
                    Row(Modifier.fillMaxWidth().clickable { viewModel.toggleDone() }.padding(horizontal = 20.dp, vertical = 16.dp)) {
                        Text("DONE", color = Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("${state.done.size}", color = Faint, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(if (state.showDone) "Hide" else "Show", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                    }
                }
                if (state.showDone) {
                    items(state.done, key = { "d${it.id}" }) { t ->
                        TodoRow(t, due(t), false, done = true, onCheck = { viewModel.setDone(t, false) }, onOpen = { openId = t.id })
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

@Composable
private fun QuickAdd(onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun submit() {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            placeholder = { Text("Add a to-do (\"essay draft tue 5pm\")") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color.White.copy(alpha = 0.6f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                cursorColor = Color.White,
                focusedPlaceholderColor = Faint,
                unfocusedPlaceholderColor = Faint,
            ),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = { submit() }, enabled = text.isNotBlank()) { Text("Add") }
    }
}

@Composable
private fun Header(title: String, detail: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)) {
        Text(title.uppercase(), color = Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        if (detail != null) {
            Spacer(Modifier.width(8.dp))
            Text(detail, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(CardShape).background(Color(0xFF5A1F1F)).padding(14.dp))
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
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(CardShape)
            .background(CardColor)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(t.title, color = Color.White, fontSize = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val bits = listOfNotNull(
            due ?: "No date",
            t.datePhrase?.let { "from \"$it\"" },
            appLabel?.let { "via $it" },
        )
        Text(bits.joinToString(" · "), color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAccept) { Text("✓ Keep") }
            OutlinedButton(onClick = onDismiss) { Text("✕ Drop") }
            TextButton(onClick = onDate) { Text(if (t.dueAt == null) "Set date" else "Change date") }
        }
    }
}

@Composable
private fun TodoRow(t: TodoEntity, due: String?, overdue: Boolean, done: Boolean, onCheck: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(CardShape)
            .background(CardColor)
            .clickable(onClick = onOpen)
            .padding(end = 14.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = done,
            onCheckedChange = { onCheck() },
            colors = CheckboxDefaults.colors(uncheckedColor = Dim),
        )
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                t.title,
                color = if (done) Faint else Color.White,
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            )
            if (due != null && !done) Text(due, color = if (overdue) Overdue else Dim, fontSize = 13.sp)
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
