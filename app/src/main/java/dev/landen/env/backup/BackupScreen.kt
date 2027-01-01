package dev.landen.env.backup

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.landen.env.core.AppContainer
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.core.SubScreen
import dev.landen.env.data.TodoEntity
import dev.landen.env.rooms.onPage
import dev.landen.env.status.Used
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Save your modes and typed to-dos to a file you pick, and load them back (after a reinstall or
 * on a new phone). Android's own backup stays off for this app on purpose.
 */
@Composable
fun BackupScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Backup?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = runCatching { export(context, container, uri) }
                .fold({ "Saved ${it.first} modes and ${it.second} to-dos." }, { "Couldn't save the file (${it.javaClass.simpleName})." })
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { read(context, uri) }
                .onSuccess { pending = it }
                .onFailure { status = (it as? IllegalArgumentException)?.message ?: "Couldn't read that file." }
        }
    }

    SubScreen("Back up and restore", onBack) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                "The backup holds your modes (with their rules, pins, cards and look, but not their photos), the to-dos you typed yourself, your notes, your alarms, your feedback " +
                    "and what you taught the Feed and Review (just the app, a sender's name, a few keywords or what you typed). " +
                    "No notification text goes in it: no Feed, no suggestions, nothing added from a notification.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = {
                runCatching { exportLauncher.launch("phone-env-backup-${LocalDate.now()}.json") }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save a backup file") }
            OutlinedButton(onClick = {
                runCatching { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            }, modifier = Modifier.fillMaxWidth()) { Text("Restore from a file") }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
        }
    }

    pending?.let { b ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = { Text("It has ${b.modes.size} modes, ${b.todos.size} to-dos, ${b.notes.size + if (b.notesPage != null) 1 else 0} notes, ${b.alarms.size} alarms, ${b.feedback.size} feedback notes and ${b.learned.size + b.tastes.size} things you taught it${if (b.roomLayout != null) ", plus your room map" else ""}. Your current modes${if (b.roomLayout != null) " and room map" else ""} are replaced; to-dos, notes, alarms and what you taught it are added to what you have.") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        status = runCatching { Restore.run(container, b, context.contentResolver) }.fold(
                            { done ->
                                "Restored ${b.modes.size} modes and added ${done.todosAdded} to-dos." +
                                    if (done.missed.isEmpty()) "" else " These didn't come back: ${done.missed.joinToString(", ")}."
                            },
                            { "Couldn't restore (${it.javaClass.simpleName}). Nothing changed." },
                        )
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

/** Only to-dos you typed and that didn't come from a notification. */
fun TodoEntity.isBackupSafe(): Boolean =
    origin == TodoRepository.ORIGIN_MANUAL && sourceFeedItemId == null && sourcePackage == null &&
        (status == TodoRepository.STATUS_ACTIVE || status == TodoRepository.STATUS_DONE)

private suspend fun export(context: Context, c: AppContainer, uri: Uri): Pair<Int, Int> {
    val modes = c.modeRepository.modes()
    val rules = c.modeRepository.rules()
    val todos = c.database().todos().all().filter { !it.deleted && it.isBackupSafe() }.map {
        BackupTodo(it.title, it.dueAt, it.hasTime, it.status == TodoRepository.STATUS_DONE, it.createdAt, it.doneAt)
    }
    val text = BackupFormat.encode(
        Backup(modes, rules, todos, c.feedback.entries.value, c.settings.current.learnedRules, c.settings.current.roomLayout.ifBlank { null }, null, c.settings.current.appGrid.ifBlank { null }, c.looks.looks.value - ModeLooksStore.BACKGROUND, c.looks.background, notes = c.notes.notes.value.onPage().map { it.copy(moving = false) }, screens = c.looks.screens.value, panelHidden = c.settings.current.panelHidden, alarms = c.alarms.book.value.alarms, codes = c.alarms.book.value.codes, tastes = c.tastes.tastes),
        System.currentTimeMillis(),
    )
    withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("no stream")
    }
    c.uses.add(Used.Backup)
    return modes.size to todos.size
}

private suspend fun read(context: Context, uri: Uri): Backup = withContext(Dispatchers.IO) {
    val text = context.contentResolver.openInputStream(uri)?.use { input ->
        val bytes = input.readNBytes(MAX_BYTES + 1)
        if (bytes.size > MAX_BYTES) throw IllegalArgumentException("That file is too big to be a Phone Env backup.")
        String(bytes)
    } ?: throw IllegalArgumentException("Couldn't open that file.")
    BackupFormat.decode(text)
}

private const val MAX_BYTES = 2_000_000
