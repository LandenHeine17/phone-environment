package dev.landen.env.feedback

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.BuildConfig
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Pill
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.voice.SpeechProblem
import dev.landen.env.voice.VoiceInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything the feedback panel shows. Plain data, so the panel can be drawn in tests. */
data class FeedbackUi(
    val entries: List<FeedbackEntry> = emptyList(),
    /** "From Home · Wind-down mode · v0.1.12" */
    val contextLine: String = "",
    val draft: String = "",
    val listening: Boolean = false,
    val level: Float = 0f,
    /** Words heard so far while you're still talking. */
    val partial: String? = null,
    val speechNote: String? = null,
    val notice: String? = null,
)

/** Swipe left on Home (or Settings → Send feedback): say or type a note about the app. */
@Composable
fun FeedbackScreen(container: AppContainer, fromScreen: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val entries by container.feedback.entries.collectAsStateWithLifecycle()
    val mode by container.modes.active.collectAsStateWithLifecycle()

    var draft by rememberSaveable { mutableStateOf("") }
    var spokenPart by rememberSaveable { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var partial by remember { mutableStateOf<String?>(null) }
    var speechNote by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingIssue by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var askIssueDone by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    fun flash(text: String) {
        notice = text
        scope.launch {
            delay(2_500)
            if (notice == text) notice = null
        }
    }

    fun appendHeard(text: String) {
        draft = listOf(draft.trimEnd(), text).filter { it.isNotBlank() }.joinToString(if (draft.isBlank()) "" else " ")
        spokenPart = true
    }

    val dialogLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !heard.isNullOrBlank()) appendHeard(heard)
    }

    fun openDialog() {
        runCatching { dialogLauncher.launch(VoiceInput.popup("Say your feedback")) }
            .onFailure { speechNote = "This phone has no speech service. Typing works." }
    }

    val setLevel: (Float) -> Unit = { level = it }
    val speech = remember {
        VoiceInput(context, VoiceInput.Kind.Dictation, object : VoiceInput.Events {
            override fun onListening() { listening = true; speechNote = null }
            override fun onLevel(level: Float) = setLevel(level)
            override fun onPartial(text: String) { partial = text }
            override fun onHeard(guesses: List<String>) {
                partial = null
                appendHeard(guesses.first())
                haptics.tick()
            }
            override fun onNothing() {
                partial = null
                speechNote = "Didn't catch that. Try again?"
            }
            override fun onStartedOver() {
                // What it had so far is kept, so only the rest has to be said again.
                partial?.let(::appendHeard)
                partial = null
                speechNote = "It dropped out for a second. Keep going."
            }
            override fun onProblem(problem: SpeechProblem) {
                partial?.let(::appendHeard)
                partial = null
                speechNote = problem.message
                // Android's own popup works without this app's mic or recognizer.
                if (problem == SpeechProblem.NoService || problem == SpeechProblem.NoMic) openDialog()
            }
            override fun onStopped() { listening = false; level = 0f }
        })
    }
    DisposableEffect(Unit) { onDispose { speech.cancel() } }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) speech.start() else openDialog()
    }

    fun onMic() {
        haptics.tick()
        when {
            speech.listening || listening -> speech.stop()
            !speech.available -> openDialog()
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> speech.start()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LifecycleResumeEffect(pendingIssue) {
        if (pendingIssue.isNotEmpty()) askIssueDone = true
        // Notes that are already in one of the repo's issues get marked sent, answered or not.
        val sync = scope.launch {
            val bodies = FeedbackIssues.bodies(BuildConfig.UPDATE_REPO)
            val unsent = container.feedback.entries.value.filter { it.sentAt == null }
            val found = FeedbackFormat.sentIn(unsent, bodies)
            if (found.isNotEmpty()) {
                container.feedback.markSent(found)
                pendingIssue = pendingIssue - found
            }
        }
        onPauseOrDispose {
            sync.cancel()
            if (speech.listening) speech.cancel()
        }
    }

    val ui = FeedbackUi(
        entries = entries,
        contextLine = listOf("From $fromScreen", "${mode.mode.name} mode", "v${BuildConfig.VERSION_NAME}").joinToString(" · "),
        draft = draft,
        listening = listening,
        level = level,
        partial = partial,
        speechNote = speechNote,
        notice = notice,
    )

    FeedbackContent(
        ui = ui,
        onBack = onBack,
        onDraftChange = { draft = it.take(FeedbackFormat.MAX_TEXT) },
        onMic = ::onMic,
        onSave = {
            val saved = container.feedback.add(draft, spokenPart, mode.mode.name, fromScreen, BuildConfig.VERSION_NAME)
            if (saved != null) {
                draft = ""
                spokenPart = false
                haptics.confirm()
                flash("Saved. Thanks!")
            }
        },
        onCopy = { e ->
            copy(context, e.text)
            flash("Copied")
        },
        onDelete = { e -> container.feedback.delete(e.id) },
        onCopyAll = {
            copy(context, FeedbackFormat.toText(entries))
            flash("Copied ${entries.size} notes")
        },
        onShareAll = { share(context, FeedbackFormat.toText(entries)) },
        onSendIssue = {
            val unsent = entries.filter { it.sentAt == null }.reversed()
            if (unsent.isNotEmpty()) {
                val (url, count) = FeedbackFormat.issueUrl(BuildConfig.UPDATE_REPO, unsent)
                val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                if (opened) pendingIssue = unsent.take(count).map { it.id }.toSet() else flash("No browser found")
            }
        },
        onDeleteAll = { confirmDeleteAll = true },
        onClearSent = { container.feedback.clearSent() },
    )

    if (askIssueDone && pendingIssue.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { askIssueDone = false; pendingIssue = emptySet() },
            title = { Text("Did you submit the issue?") },
            text = { Text("If you pressed Submit on GitHub, I'll mark ${pendingIssue.size} note(s) as sent so they don't go in the next issue too.") },
            confirmButton = {
                TextButton(onClick = {
                    container.feedback.markSent(pendingIssue)
                    askIssueDone = false
                    pendingIssue = emptySet()
                }) { Text("Yes, mark sent") }
            },
            dismissButton = { TextButton(onClick = { askIssueDone = false; pendingIssue = emptySet() }) { Text("Not yet") } },
        )
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Delete all feedback?") },
            text = { Text("All ${entries.size} notes go. Copy or share them first if you want to keep them.") },
            confirmButton = {
                TextButton(onClick = { container.feedback.clearAll(); confirmDeleteAll = false }) {
                    Text("Delete all", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") } },
        )
    }
}

private fun copy(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Feedback", text))
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Phone Env feedback")
        .putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Share feedback").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The panel itself: your notes above, the composer with the big mic at the bottom where your thumb is. */
@Composable
fun FeedbackContent(
    ui: FeedbackUi,
    onBack: () -> Unit,
    onDraftChange: (String) -> Unit,
    onMic: () -> Unit,
    onSave: () -> Unit,
    onCopy: (FeedbackEntry) -> Unit,
    onDelete: (FeedbackEntry) -> Unit,
    onCopyAll: () -> Unit,
    onShareAll: () -> Unit,
    onSendIssue: () -> Unit,
    onDeleteAll: () -> Unit,
    onClearSent: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    var showSent by remember { mutableStateOf(false) }
    val unsent = ui.entries.count { it.sentAt == null }
    val sent = ui.entries.filter { it.sentAt != null }
    EnvPanel(
        title = "Feedback",
        subtitle = when {
            ui.entries.isEmpty() -> "Say or type what to change"
            unsent == 0 -> "All on GitHub"
            else -> "$unsent new"
        },
        onBack = onBack,
        actions = {
            if (ui.entries.isNotEmpty()) {
                IconButton(onClick = onShareAll) { Icon(Icons.Filled.Share, contentDescription = "Share all") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Copy all") }, leadingIcon = { Icon(EnvIcons.Copy, null) }, onClick = { menu = false; onCopyAll() })
                        DropdownMenuItem(text = { Text("Delete all") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; onDeleteAll() })
                    }
                }
            }
        },
        bottomBar = { Composer(ui, onDraftChange, onMic, onSave) },
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            reverseLayout = false,
        ) {
            if (ui.entries.isEmpty()) {
                item("empty") {
                    EmptyState(
                        icon = EnvIcons.Feedback,
                        title = "Anything bugging you?",
                        body = "Tap the mic and say it, or type below. Each note keeps the time, the mode and the screen you came from, so it's easy to act on later.",
                    )
                }
            } else if (unsent > 0) {
                item("github") {
                    EnvCard(color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(
                            if (unsent == 1) "1 note isn't on GitHub yet" else "$unsent notes aren't on GitHub yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            "Opens a new issue in your browser with the notes filled in. Nothing is posted until you press Submit there.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(onClick = onSendIssue) { Text("Open as a GitHub issue") }
                    }
                }
            }
            // Notes already on GitHub step out of the way, so the list only shows what's new.
            items(ui.entries.filter { it.sentAt == null }, key = { it.id }) { e -> EntryCard(e, onCopy = { onCopy(e) }, onDelete = { onDelete(e) }) }
            if (sent.isNotEmpty()) {
                item("sent") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            if (sent.size == 1) "1 note is already on GitHub" else "${sent.size} notes are already on GitHub",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showSent = !showSent }) { Text(if (showSent) "Hide" else "Show") }
                        TextButton(onClick = onClearSent) { Text("Clear") }
                    }
                }
                if (showSent) items(sent, key = { it.id }) { e -> EntryCard(e, onCopy = { onCopy(e) }, onDelete = { onDelete(e) }) }
            }
        }
    }
}

@Composable
private fun EntryCard(e: FeedbackEntry, onCopy: () -> Unit, onDelete: () -> Unit) {
    EnvCard(contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
        Text(e.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(end = 8.dp))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                FeedbackFormat.context(e),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (e.sentAt != null) Pill("On GitHub")
            IconButton(onClick = onCopy) { Icon(EnvIcons.Copy, contentDescription = "Copy", modifier = Modifier.size(20.dp)) }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete", modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun Composer(ui: FeedbackUi, onDraftChange: (String) -> Unit, onMic: () -> Unit, onSave: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(12.dp)
            .animateContentSize(),
    ) {
        Text(ui.contextLine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        TextField(
            value = ui.draft,
            onValueChange = onDraftChange,
            placeholder = { Text(if (ui.listening) "Listening…" else "What would make this better?") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            maxLines = 6,
            shape = RoundedCornerShape(16.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        AnimatedVisibility(visible = ui.partial != null || ui.speechNote != null || ui.notice != null, enter = fadeIn(), exit = fadeOut()) {
            val line = ui.notice ?: ui.partial?.let { "“$it”" } ?: ui.speechNote.orEmpty()
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = if (ui.notice != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            MicButton(listening = ui.listening, level = ui.level, onClick = onMic)
            Spacer(Modifier.width(12.dp))
            Text(
                if (ui.listening) "Tap to stop" else "Tap to talk",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onSave, enabled = ui.draft.isNotBlank(), modifier = Modifier.height(48.dp)) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MicButton(listening: Boolean, level: Float, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val wave by pulse.animateFloat(1f, 1.18f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "wave")
    val ring by animateFloatAsState(if (listening) 1f + level * 0.35f else 1f, label = "ring")
    val accent = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
        if (listening) {
            Box(Modifier.size(56.dp).scale(maxOf(wave, ring)).clip(CircleShape).background(accent.copy(alpha = 0.25f)))
        }
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(if (listening) accent else MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                EnvIcons.Mic,
                contentDescription = if (listening) "Stop listening" else "Talk",
                tint = if (listening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
