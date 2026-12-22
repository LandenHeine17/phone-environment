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
import dev.landen.env.core.SubScreen
import dev.landen.env.data.TodoEntity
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
                "The backup holds your modes (with their rules, pins and cards), the to-dos you typed yourself, your feedback notes " +
                    "and what the Feed learned from your long-presses (just the app, a sender's name or a few keywords). " +
                    "No notification text goes in it: no Feed, no suggested to-dos, nothing added from a notification.",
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
            text = { Text("It has ${b.modes.size} modes, ${b.todos.size} to-dos, ${b.feedback.size} feedback notes and ${b.learned.size} learned Feed rules${if (b.roomLayout != null) ", plus your room map" else ""}. Your current modes${if (b.roomLayout != null) " and room map" else ""} are replaced; to-dos, notes and learned rules are added to what you have.") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        status = runCatching { restore(container, b) }
                            .fold({ "Restored ${b.modes.size} modes and added $it to-dos." }, { "Couldn't restore (${it.javaClass.simpleName}). Nothing changed." })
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
        Backup(modes, rules, todos, c.feedback.entries.value, c.settings.current.learnedRules, c.settings.current.roomLayout.ifBlank { null }, c.notes.text.value, c.settings.current.appGrid.ifBlank { null }),
        System.currentTimeMillis(),
    )
    withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("no stream")
    }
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

private suspend fun restore(c: AppContainer, b: Backup): Int {
    c.modeRepository.replaceAll(b.modes, b.rules)
    c.modes.choose(null)
    if (b.feedback.isNotEmpty()) c.feedback.merge(b.feedback)
    b.roomLayout?.let { layout -> c.settings.update { it.copy(roomLayout = layout) } }
    b.notes?.let { c.notes.merge(it) }
    // Apps come back; widgets only if this is the same install (Android gives new installs new widget ids).
    b.appGrid?.let { grid -> c.settings.update { it.copy(appGrid = grid) } }
    if (b.learned.isNotEmpty()) c.settings.update { s ->
        val mine = s.learnedRules.filterNot { r -> b.learned.any { it.sameTarget(r) } }
        s.copy(learnedRules = (b.learned + mine).distinctBy { it.id })
    }
    val dao = c.database().todos()
    var added = 0
    b.todos.forEach { t ->
        val id = dao.insert(
            TodoEntity(
                title = t.title,
                dueAt = t.dueAt,
                hasTime = t.hasTime,
                datePhrase = null,
                sourceFeedItemId = null,
                sourcePackage = null,
                patternKey = null,
                origin = TodoRepository.ORIGIN_MANUAL,
                status = if (t.done) TodoRepository.STATUS_DONE else TodoRepository.STATUS_ACTIVE,
                createdAt = t.createdAt,
                doneAt = t.doneAt,
                // Same key as when you typed it, so restoring twice (or onto the same phone) does not double up.
                dedupeKey = "manual|${t.createdAt}|${t.title.hashCode()}",
            ),
        )
        if (id > 0) added++
    }
    return added
}

private const val MAX_BYTES = 2_000_000
