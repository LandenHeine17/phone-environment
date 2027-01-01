package dev.landen.env.feedback

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import dev.landen.env.settings.SettingsActivity
import dev.landen.env.settings.SettingsPage
import dev.landen.env.status.Used
import dev.landen.env.voice.SpeechEnd
import dev.landen.env.voice.SpeechProblem
import dev.landen.env.voice.SpeechTry
import dev.landen.env.voice.VoiceInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything the feedback panel shows. Plain data, so the panel can be drawn in tests. */
data class FeedbackUi(
    val entries: List<FeedbackEntry> = emptyList(),
    /** "From Home · Wind-down mode · v0.1.12" */
    val contextLine: String = "",
    val draft: String = "",
    val listening: Boolean = false,
    /** Listening for real. Until then the phone is still getting its recognizer going. */
    val ready: Boolean = true,
    val who: String = "",
    val level: Float = 0f,
    /** Words heard so far while you're still talking. */
    val partial: String? = null,
    val speechNote: String? = null,
    /** Listening here didn't work out, so Android's own voice box is offered too. */
    val otherWay: Boolean = false,
    val notice: String? = null,
    /** Pictures waiting with the draft. */
    val pictures: List<String> = emptyList(),
    /** Your GitHub key is set up, so notes go straight from here, pictures and all. */
    val direct: Boolean = false,
    val sending: Boolean = false,
)

/** Swipe left on Home (or Settings → Send feedback): say or type a note about the app. */
@Composable
fun FeedbackScreen(container: AppContainer, fromScreen: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val entries by container.feedback.entries.collectAsStateWithLifecycle()
    val mode by container.modes.active.collectAsStateWithLifecycle()

    val store = container.feedback
    var listening by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var otherWay by remember { mutableStateOf(false) }
    var gaveUp by remember { mutableStateOf(false) }
    /** Whose recognizer is listening. */
    var who by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var partial by remember { mutableStateOf<String?>(null) }
    var speechNote by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingIssue by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var askIssueDone by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    val login by container.github.login.collectAsStateWithLifecycle()
    /** The saved note the picked pictures are for; null is the draft. */
    var picturesFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var looking by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmSend by remember { mutableStateOf(false) }
    var needsKey by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun flash(text: String) {
        notice = text
        scope.launch {
            delay(2_500)
            if (notice == text) notice = null
        }
    }

    fun appendHeard(text: String) {
        store.draft = listOf(store.draft.trimEnd(), text).filter { it.isNotBlank() }.joinToString(if (store.draft.isBlank()) "" else " ")
        store.draftSpoken = true
    }

    val dialogLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !heard.isNullOrBlank()) {
            appendHeard(heard)
            container.micWay.heardByBox()
            speechNote = null
            otherWay = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(FeedbackFormat.MAX_PICTURES)) { uris ->
        val note = picturesFor
        val room = FeedbackFormat.MAX_PICTURES - (if (note == null) store.draftPictures.size else entries.firstOrNull { it.id == note }?.pictures?.size ?: 0)
        if (uris.isNotEmpty()) scope.launch {
            val names = uris.take(room).mapNotNull { container.feedback.pictures.keep(it) }
            if (note == null) store.draftPictures = (store.draftPictures + names).take(FeedbackFormat.MAX_PICTURES) else container.feedback.addPictures(note, names)
            if (names.size < uris.size) flash(if (room < uris.size) "At most ${FeedbackFormat.MAX_PICTURES} pictures a note" else "Couldn't read one of them")
        }
    }

    fun pickPictures(note: Long?) {
        picturesFor = note
        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { flash("Couldn't open your photos") }
    }

    fun openIssuePage(unsent: List<FeedbackEntry>) {
        val (url, count) = FeedbackFormat.issueUrl(BuildConfig.UPDATE_REPO, unsent)
        val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (opened) pendingIssue = unsent.take(count).map { it.id }.toSet() else flash("No browser found")
    }

    fun sendNow(notes: List<FeedbackEntry>) {
        if (sending) return
        sending = true
        // Finishes even if you move on to another room.
        container.appScope.launch(Dispatchers.Main) {
            when (val r = container.github.send(notes, container.feedback.pictures::file)) {
                is GitHubSender.Sent.Done -> {
                    container.feedback.markSent(notes.map { it.id }.toSet(), r.issue)
                    container.uses.add(Used.FeedbackSent)
                    flash("Sent to GitHub")
                }
                is GitHubSender.Sent.Problem -> problem = r.text
            }
            sending = false
        }
    }

    fun openDialog() {
        runCatching { dialogLauncher.launch(VoiceInput.popup("Say your feedback")) }
            .onFailure { speechNote = "This phone has no speech service. Typing works."; otherWay = false }
    }

    val setLevel: (Float) -> Unit = { level = it }
    val setWho: (String) -> Unit = { who = it }
    val speech = remember {
        VoiceInput(context, VoiceInput.Kind.Dictation, object : VoiceInput.Events {
            private var lastTry: SpeechTry? = null
            override fun onStarting() { gaveUp = false; listening = true; ready = false; speechNote = null; otherWay = false }
            override fun onWho(who: String) = setWho(who)
            override fun onListening() { ready = true }
            override fun onEnd(end: SpeechEnd) = container.speechLog.add(VoiceInput.Kind.Dictation, end)
            override fun onTry(t: SpeechTry) { lastTry = t; container.speechLog.add(t) }
            override fun onLevel(level: Float) = setLevel(level)
            override fun onPartial(text: String) { partial = text }
            override fun onHeard(guesses: List<String>) {
                partial = null
                container.micWay.heardHere()
                appendHeard(guesses.first())
                haptics.tick()
            }
            override fun onNothing() {
                partial = null
                speechNote = "Didn't catch that. Try again?"
                otherWay = true
                // Tapping stop before saying anything isn't a miss.
                if (!(gaveUp && lastTry?.loud != true) && container.micWay.missedHere()) openDialog()
            }
            override fun onStartedOver() {
                // What it had so far is kept, so only the rest has to be said again.
                partial?.let(::appendHeard)
                partial = null
                speechNote = "It dropped out for a second. Keep going."
            }
            override fun onProblem(problem: SpeechProblem) {
                val some = partial
                some?.let(::appendHeard)
                partial = null
                speechNote = problem.message
                otherWay = true
                container.uses.add(Used.SpeechProblem)
                container.micWay.missedHere()
                // Android's own popup works without this app's mic or recognizer. With half a note already in, that's yours to pick.
                if (some == null) openDialog()
            }
            override fun onStopped() { listening = false; level = 0f }
        })
    }
    // Leaving while it listens: what it has so far stays in the note.
    fun leave() {
        partial?.let(::appendHeard)
        partial = null
        speech.cancel()
    }
    DisposableEffect(Unit) { onDispose { leave() } }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) speech.start() else openDialog()
    }

    fun onMic() {
        haptics.tick()
        when {
            speech.listening || listening -> { gaveUp = true; speech.stop() }
            !speech.available || container.micWay.box -> { speechNote = null; openDialog() }
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> speech.start()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LifecycleResumeEffect(pendingIssue) {
        if (pendingIssue.isNotEmpty()) askIssueDone = true
        // Notes that are already in one of the repo's issues get marked sent, answered or not.
        val sync = scope.launch {
            val issues = FeedbackIssues.read(BuildConfig.UPDATE_REPO)
            if (issues.isNotEmpty()) container.feedback.checkedAt = System.currentTimeMillis()
            val unsent = container.feedback.entries.value.filter { it.sentAt == null }
            val found = FeedbackFormat.sentIn(unsent, issues)
            if (found.isNotEmpty()) {
                container.feedback.markSent(found)
                pendingIssue = pendingIssue - found
            }
            // And the ones whose issue is solved are done with.
            val solved = FeedbackFormat.solved(container.feedback.entries.value, issues)
            if (solved.isNotEmpty()) {
                container.feedback.dropSolved(solved)
                flash(if (solved.size == 1) "1 note is fixed, so it's gone from here" else "${solved.size} notes are fixed, so they're gone from here")
            }
        }
        onPauseOrDispose {
            sync.cancel()
            if (speech.listening) leave()
        }
    }

    val ui = FeedbackUi(
        entries = entries,
        contextLine = listOf("From $fromScreen", "${mode.mode.name} mode", "v${BuildConfig.VERSION_NAME}").joinToString(" · "),
        draft = store.draft,
        listening = listening,
        ready = ready,
        who = who,
        level = level,
        partial = partial,
        speechNote = speechNote,
        otherWay = otherWay && !listening,
        notice = notice,
        pictures = store.draftPictures,
        direct = login != null,
        sending = sending,
    )

    FeedbackContent(
        ui = ui,
        onBack = onBack,
        onDraftChange = { store.draft = it.take(FeedbackFormat.MAX_TEXT) },
        onMic = ::onMic,
        onOtherWay = { haptics.tick(); speechNote = null; otherWay = false; openDialog() },
        onSave = {
            val saved = container.feedback.add(store.draft, store.draftSpoken, mode.mode.name, fromScreen, BuildConfig.VERSION_NAME, store.draftPictures.filter { container.feedback.pictures.file(it).exists() })
            if (saved != null) {
                store.draft = ""
                store.draftPictures = emptyList()
                store.draftSpoken = false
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
            when {
                unsent.isEmpty() -> Unit
                login != null -> confirmSend = true
                unsent.any { it.pictures.isNotEmpty() } -> needsKey = true
                else -> openIssuePage(unsent)
            }
        },
        onDeleteAll = { confirmDeleteAll = true },
        onClearSent = { container.feedback.clearSent() },
        onAddPictures = { e -> pickPictures(e?.id) },
        onRemovePicture = { name -> store.draftPictures = store.draftPictures - name },
        onOpenPicture = { looking = it },
        loadPicture = container.feedback.pictures::read,
    )

    looking?.let { name ->
        val note = entries.firstOrNull { name in it.pictures }
        PictureDialog(
            name, container.feedback.pictures::read,
            onRemove = if (note?.sentAt != null) null else ({
                if (note != null) container.feedback.removePicture(note.id, name) else store.draftPictures = store.draftPictures - name
                looking = null
            }),
            onClose = { looking = null },
        )
    }

    if (confirmSend) {
        val unsent = entries.filter { it.sentAt == null }.reversed()
        val n = unsent.sumOf { it.pictures.size }
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            title = { Text(if (unsent.size == 1) "Send this note to GitHub?" else "Send ${unsent.size} notes to GitHub?") },
            text = {
                Text(
                    "This posts an issue as $login on ${BuildConfig.UPDATE_REPO}, which is public. " +
                        (FeedbackFormat.pictureCount(n)?.let { "Anyone can see the $it too, so check for names, messages or anything else private." } ?: "Anyone can read it."),
                )
            },
            confirmButton = { TextButton(onClick = { confirmSend = false; sendNow(unsent) }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { confirmSend = false }) { Text("Cancel") } },
        )
    }

    if (needsKey) {
        AlertDialog(
            onDismissRequest = { needsKey = false },
            title = { Text("Pictures need a GitHub key") },
            text = { Text("GitHub's page can't take pictures from an app. Set up a key once and notes go straight from here with their pictures. Or open the page now and add the pictures there yourself.") },
            confirmButton = { TextButton(onClick = { needsKey = false; SettingsActivity.open(context, SettingsPage.GitHub) }) { Text("Set it up") } },
            dismissButton = { TextButton(onClick = { needsKey = false; openIssuePage(entries.filter { it.sentAt == null }.reversed()) }) { Text("Open the page") } },
        )
    }

    problem?.let { text ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text("Not sent") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { problem = null }) { Text("OK") } },
        )
    }

    if (askIssueDone && pendingIssue.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { askIssueDone = false; pendingIssue = emptySet() },
            title = { Text("Did you submit the issue?") },
            text = { Text("If you pressed Submit on GitHub, I'll mark ${pendingIssue.size} note(s) as sent so they don't go in the next issue too.") },
            confirmButton = {
                TextButton(onClick = {
                    container.feedback.markSent(pendingIssue)
                    container.uses.add(Used.FeedbackSent)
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
    onOtherWay: () -> Unit = {},
    onSave: () -> Unit,
    onCopy: (FeedbackEntry) -> Unit,
    onDelete: (FeedbackEntry) -> Unit,
    onCopyAll: () -> Unit,
    onShareAll: () -> Unit,
    onSendIssue: () -> Unit,
    onDeleteAll: () -> Unit,
    onClearSent: () -> Unit = {},
    /** For a saved note, or null for the one you're writing. */
    onAddPictures: (FeedbackEntry?) -> Unit = {},
    onRemovePicture: (String) -> Unit = {},
    onOpenPicture: (String) -> Unit = {},
    loadPicture: suspend (String, Int) -> Bitmap? = { _, _ -> null },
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
        bottomBar = { Composer(ui, onDraftChange, onMic, onOtherWay, onSave, { onAddPictures(null) }, onRemovePicture, onOpenPicture, loadPicture) },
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
                            if (ui.direct) "Goes to GitHub as one issue, pictures included. It asks before anything is posted."
                            else "Opens a new issue in your browser with the notes filled in. Nothing is posted until you press Submit there.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(onClick = onSendIssue, enabled = !ui.sending) {
                            Text(if (ui.sending) "Sending…" else if (ui.direct) "Send to GitHub" else "Open as a GitHub issue")
                        }
                    }
                }
            }
            // Notes already on GitHub step out of the way, so the list only shows what's new.
            items(ui.entries.filter { it.sentAt == null }, key = { it.id }) { e -> EntryCard(e, onCopy = { onCopy(e) }, onDelete = { onDelete(e) }, onPictures = { onAddPictures(e) }, onOpenPicture, loadPicture) }
            if (sent.isNotEmpty()) {
                item("sent") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            if (sent.size == 1) "1 note is already on GitHub. It goes away once it's fixed." else "${sent.size} notes are already on GitHub. They go away once they're fixed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showSent = !showSent }) { Text(if (showSent) "Hide" else "Show") }
                        TextButton(onClick = onClearSent) { Text("Clear") }
                    }
                }
                if (showSent) items(sent, key = { it.id }) { e -> EntryCard(e, onCopy = { onCopy(e) }, onDelete = { onDelete(e) }, onPictures = { onAddPictures(e) }, onOpenPicture, loadPicture) }
            }
        }
    }
}

@Composable
private fun EntryCard(e: FeedbackEntry, onCopy: () -> Unit, onDelete: () -> Unit, onPictures: () -> Unit, onOpenPicture: (String) -> Unit, loadPicture: suspend (String, Int) -> Bitmap?) {
    EnvCard(contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
        Text(e.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(end = 8.dp))
        if (e.pictures.isNotEmpty()) Pictures(e.pictures, onOpenPicture, null, loadPicture, Modifier.padding(top = 10.dp, end = 8.dp))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                FeedbackFormat.context(e),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (e.sentAt != null) Pill("On GitHub")
            else if (e.pictures.size < FeedbackFormat.MAX_PICTURES) IconButton(onClick = onPictures) { Icon(EnvIcons.Picture, contentDescription = "Add pictures to this note", modifier = Modifier.size(20.dp)) }
            IconButton(onClick = onCopy) { Icon(EnvIcons.Copy, contentDescription = "Copy", modifier = Modifier.size(20.dp)) }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete", modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun Composer(
    ui: FeedbackUi,
    onDraftChange: (String) -> Unit,
    onMic: () -> Unit,
    onOtherWay: () -> Unit,
    onSave: () -> Unit,
    onAddPictures: () -> Unit,
    onRemovePicture: (String) -> Unit,
    onOpenPicture: (String) -> Unit,
    loadPicture: suspend (String, Int) -> Bitmap?,
) {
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
            placeholder = { Text(if (ui.listening && ui.ready) "Listening…" else if (ui.listening) "Getting ready…" else "What would make this better?") },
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
        if (ui.pictures.isNotEmpty()) Pictures(ui.pictures, onOpenPicture, onRemovePicture, loadPicture, Modifier.padding(4.dp))
        AnimatedVisibility(visible = ui.partial != null || ui.speechNote != null || ui.notice != null, enter = fadeIn(), exit = fadeOut()) {
            val line = ui.notice ?: ui.partial?.let { "“$it”" } ?: ui.speechNote.orEmpty()
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = if (ui.notice != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        if (ui.otherWay) TextButton(onClick = onOtherWay) { Text("Use Android's voice box") }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            MicButton(listening = ui.listening, level = ui.level, onClick = onMic)
            Spacer(Modifier.width(12.dp))
            Text(
                if (ui.listening && !ui.ready) "Getting ready…" else if (ui.listening && ui.who.isNotEmpty()) "Tap to stop. ${ui.who.replaceFirstChar { it.uppercase() }} is listening." else if (ui.listening) "Tap to stop" else "Tap to talk",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onAddPictures, enabled = ui.pictures.size < FeedbackFormat.MAX_PICTURES) { Icon(EnvIcons.Picture, contentDescription = "Add pictures") }
            Spacer(Modifier.width(4.dp))
            Button(onClick = onSave, enabled = ui.draft.isNotBlank() || ui.pictures.isNotEmpty(), modifier = Modifier.height(48.dp)) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A row of small pictures: tap one to see it whole. */
@Composable
private fun Pictures(names: List<String>, onOpen: (String) -> Unit, onRemove: ((String) -> Unit)?, load: suspend (String, Int) -> Bitmap?, modifier: Modifier = Modifier) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(names, key = { _, n -> n }) { i, name ->
            val picture by produceState<Bitmap?>(null, name) { value = load(name, 400) }
            Box(
                Modifier.height(112.dp).width(72.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClickLabel = "See it whole") { onOpen(name) }
                    .semantics { contentDescription = "Picture ${i + 1}" },
            ) {
                picture?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (onRemove != null) Box(
                    Modifier.align(Alignment.TopEnd).size(36.dp).clickable(onClickLabel = "Remove") { onRemove(name) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close, contentDescription = "Remove picture ${i + 1}", tint = Color.White,
                        modifier = Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PictureDialog(name: String, load: suspend (String, Int) -> Bitmap?, onRemove: (() -> Unit)?, onClose: () -> Unit) {
    val picture by produceState<Bitmap?>(null, name) { value = load(name, 2400) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                picture?.let { b -> Image(remember(b) { b.asImageBitmap() }, "The picture", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onClose) { Text("Done") }
            }
        }
    }
}

@Composable
private fun MicButton(listening: Boolean, level: Float, onClick: () -> Unit) {
    val ring by animateFloatAsState(if (listening) 1f + level * 0.35f else 1f, label = "ring")
    val accent = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
        if (listening) {
            // Only while it listens: this draws every frame for as long as it's here.
            val wave by rememberInfiniteTransition(label = "pulse").animateFloat(1f, 1.18f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "wave")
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
