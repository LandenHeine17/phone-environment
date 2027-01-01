package dev.landen.env.voice

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.telecom.TelecomManager
import android.text.format.DateFormat
import android.telephony.SmsManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.landen.env.EnvApp
import dev.landen.env.alarms.Alarm
import dev.landen.env.alarms.AlarmEditActivity
import dev.landen.env.alarms.AlarmTimes
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.looks.LocalScreenPicture
import dev.landen.env.looks.PictureScreen
import dev.landen.env.looks.WithPicture
import dev.landen.env.looks.picture
import dev.landen.env.looks.rememberScreenPicture
import dev.landen.env.status.Used
import dev.landen.env.todo.TodoFormat
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shake commands: chop twice, say what you want. "Add milk to my list", "call mom", "text Abby I'm
 * running late", "make a note: …". Plain ways of saying it are read by rules right away; anything looser goes to the
 * on-phone model when it's imported. To-dos and notes are saved straight away with Undo. Calls and texts always
 * stop on a screen with who and what, and nothing happens until you tap.
 *
 * Shows over the lock screen and listens right away; doing anything needs an unlock first.
 */
class CommandActivity : ComponentActivity() {

    private val container get() = (application as EnvApp).container

    sealed interface Ui {
        data class Listening(val title: String, val partial: String? = null, val hint: String? = null) : Ui
        data class Thinking(val heard: String) : Ui
        data class Unlock(val heard: String?) : Ui
        data class NeedContacts(val guesses: List<String>) : Ui
        data class ConfirmCall(val person: Person?, val number: String) : Ui
        data class ConfirmText(val person: Person, val number: Int) : Ui
        data class Pick(val outcome: Outcome.Pick) : Ui
        data class NoPerson(val who: String, val todo: String) : Ui
        data class Added(val id: Long, val title: String, val due: String?) : Ui
        data class NoteSaved(val id: Long, val text: String) : Ui
        data class TimerSet(val seconds: Int, val label: String?) : Ui
        data class AlarmSet(val id: Int, val title: String, val body: String) : Ui
        data class Sending(val name: String) : Ui
        data class Done(val title: String, val body: String? = null) : Ui
        data class NotSent(val person: Person, val number: Int, val say: String) : Ui
        data class GaveUp(val heard: String?) : Ui
        data class Problem(val message: String) : Ui
        data object NeedMic : Ui
    }

    private var ui by mutableStateOf<Ui>(Ui.Listening(PROMPT))
    /** The words of the text being confirmed; you can edit them. */
    private var draft by mutableStateOf("")
    private var level by mutableFloatStateOf(0f)
    private var tries = 0
    private var awaitingUnlock = false
    private var afterUnlock: (() -> Unit)? = null
    private var heardLast: String? = null
    /** Set while asking "What should it say?". */
    private var textTo: Ui.ConfirmText? = null
    /** Set while asking "For how long?". */
    private var timerFor: Outcome.Timer? = null
    /** Set while asking "What's the note?". */
    private var askingNote = false
    private var job: Job? = null
    private var closeJob: Job? = null
    private var warming = false
    private var smsReceiver: BroadcastReceiver? = null
    private lateinit var input: VoiceInput
    private var session: dev.landen.env.ideas.model.ModelClient.Session? = null

    private var afterPermission: ((Boolean) -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val next = afterPermission
        afterPermission = null
        next?.invoke(ok)
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun withPermission(p: String, then: (Boolean) -> Unit) {
        if (has(p)) then(true) else {
            afterPermission = then
            runCatching { permission.launch(p) }.onFailure { afterPermission = null; then(false) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(false)
        if (savedInstanceState == null) container.uses.add(Used.Shake)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        input = VoiceInput(this, VoiceInput.Kind.Command, object : VoiceInput.Events {
            override fun onLevel(level: Float) { this@CommandActivity.level = level }
            override fun onPartial(text: String) {
                val u = ui
                if (u is Ui.Listening) ui = u.copy(partial = text, hint = null)
                maybeWarm(text)
            }
            override fun onEnd(end: SpeechEnd) = container.speechLog.add(VoiceInput.Kind.Command, end)
            override fun onTry(t: SpeechTry) = container.speechLog.add(t)
            override fun onHeard(guesses: List<String>) = heard(guesses)
            override fun onNothing() = missed(null)
            override fun onProblem(problem: SpeechProblem) { level = 0f; ui = Ui.Problem(problem.message); container.uses.add(Used.SpeechProblem) }
            override fun onStartedOver() {
                level = 0f
                ui = Ui.Listening("Lost you for a second. Say it again.")
            }
        })
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            // A stray tap shouldn't throw away a text you're editing.
                            if (ui !is Ui.ConfirmText && ui !is Ui.NotSent) close()
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    AnimatedVisibility(visible = shown, enter = slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180))) { WithPicture(rememberScreenPicture(container.looks, PictureScreen.Voice)) { Panel() } }
                }
            }
        }
        start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        container.uses.add(Used.Shake)
        startOver()
    }

    override fun onStart() {
        super.onStart()
        container.twist.commandShowing = true
        // Came back after an unlock that never called back: carry on instead of staying stuck.
        if (awaitingUnlock && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) unlocked()
    }

    override fun onStop() {
        super.onStop()
        container.twist.commandShowing = false
        if (!awaitingUnlock && afterPermission == null && !isChangingConfigurations) {
            input.cancel()
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        job?.cancel()
        closeJob?.cancel()
        input.cancel()
        session?.close()
        smsReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
    }

    // --- Listening ---

    private fun startOver() {
        awaitingUnlock = false
        afterUnlock = null
        job?.cancel()
        closeJob?.cancel()
        input.cancel()
        tries = 0
        textTo = null
        timerFor = null
        askingNote = false
        heardLast = null
        start()
    }

    private fun start() {
        if (has(Manifest.permission.RECORD_AUDIO)) listen(PROMPT, EXAMPLE) else ui = Ui.NeedMic
    }

    private fun listen(title: String, hint: String? = null) {
        level = 0f
        ui = Ui.Listening(title, hint = hint)
        job?.cancel()
        job = lifecycleScope.launch {
            // Names from your contacts help the recognizer spell them.
            val people = container.people.load()
            input.hints = HINTS + people.sortedByDescending { it.starred }.flatMap { listOf(it.name.substringBefore(' ')) + it.nicknames }.distinct()
            input.start()
        }
    }

    private fun missed(heard: String?) {
        level = 0f
        tries++
        if (tries >= MAX_TRIES) {
            ui = Ui.GaveUp(heard ?: heardLast)
            container.uses.add(Used.ShakeMissed)
            return
        }
        val asking = when {
            textTo != null -> SAY
            timerFor != null -> HOW_LONG
            askingNote -> WHAT_NOTE
            else -> "Didn't catch that. Say it again."
        }
        val hint = heard?.let { "Heard \"$it\"" }
        ui = Ui.Listening("Didn't catch that", hint = hint)
        job?.cancel()
        job = lifecycleScope.launch {
            delay(450) // let the recognizer let go of the mic
            listen(asking, hint)
        }
    }

    // --- Understanding ---

    private fun modelReady() = container.settings.current.modelOn && container.modelStore.isReady

    private fun session() = session ?: container.modelClient.Session().also { session = it }

    /** Starts loading the model while you're still talking, but only when the rules look like they'll need help. */
    private fun maybeWarm(partial: String) {
        if (warming || textTo != null || timerFor != null || askingNote || partial.count { it == ' ' } < 2 || !modelReady()) return
        lifecycleScope.launch {
            val people = container.people.load()
            val d = withContext(Dispatchers.Default) { CommandBrain.rules(listOf(partial), people, ZonedDateTime.now()) }
            if (!d.sure && !warming) {
                warming = true
                session().warmUp()
            }
        }
    }

    private fun heard(guesses: List<String>) {
        level = 0f
        textTo?.let { t ->
            val say = CommandRules.message(guesses.first())
            textTo = null
            draft = say
            ui = t
            return
        }
        timerFor?.let { t ->
            val seconds = guesses.firstNotNullOfOrNull { SpokenTimer.read("set a timer for ${CommandRules.tidy(it).removePrefix("for ")}")?.seconds }
            if (seconds == null) return missed(guesses.first())
            timerFor = null
            whenUnlocked { setTimer(seconds, t.label) }
            return
        }
        heardLast = guesses.first()
        if (askingNote) {
            askingNote = false
            whenUnlocked { addNote(CommandRules.noteText(guesses.first()) ?: guesses.first()) }
            return
        }
        job?.cancel()
        job = lifecycleScope.launch {
            val people = container.people.load()
            val now = ZonedDateTime.now()
            var d = withContext(Dispatchers.Default) { CommandBrain.rules(guesses, people, now) }
            val words = d.heard
            if (!d.sure && words != null && modelReady()) {
                ui = Ui.Thinking(words)
                val rules = d
                val prompt = withContext(Dispatchers.Default) { CommandPrompt.full(words, CommandBrain.namesIn(words, people)) }
                val answer = session().ask(CommandPrompt.SYSTEM, prompt, MODEL_WAIT_MS)
                d = withContext(Dispatchers.Default) { CommandBrain.withModel(answer, rules, people, now) }
            }
            d.heard?.let { heardLast = it }
            val o = d.outcome
            when {
                o is Outcome.Unclear -> missed(o.heard)
                o is Outcome.NoSuchPerson && !container.people.allowed() -> whenUnlocked { ui = Ui.NeedContacts(guesses) }
                else -> whenUnlocked { act(o) }
            }
        }
    }

    /** Listening works on the lock screen; seeing people and doing things doesn't, until you unlock. */
    private fun whenUnlocked(then: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isKeyguardLocked) {
            then()
            return
        }
        ui = Ui.Unlock(heardLast)
        awaitingUnlock = true
        afterUnlock = then
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = unlocked()
            override fun onDismissCancelled() { awaitingUnlock = false; finish() }
            override fun onDismissError() { awaitingUnlock = false; finish() }
        })
    }

    /** Runs what was waiting for the unlock, once. */
    private fun unlocked() {
        awaitingUnlock = false
        val next = afterUnlock
        afterUnlock = null
        next?.invoke()
    }

    // --- Doing ---

    private fun act(o: Outcome) {
        when (o) {
            is Outcome.AddTodo -> addTodo(o.task)
            is Outcome.AddNote -> if (o.text != null) addNote(o.text) else {
                askingNote = true
                tries = 0
                listen(WHAT_NOTE)
            }
            is Outcome.CallNumber -> ui = Ui.ConfirmCall(null, o.number)
            is Outcome.Call -> ui = Ui.ConfirmCall(o.person, o.person.numbers[o.number].number)
            is Outcome.Text -> startText(o.person, o.number, o.say)
            is Outcome.Timer -> if (o.seconds != null) setTimer(o.seconds, o.label) else {
                timerFor = o
                tries = 0
                listen(HOW_LONG, "\"5 minutes\", \"an hour and a half\"")
            }
            is Outcome.SetAlarm -> setAlarm(o.wish)
            is Outcome.Pick -> ui = Ui.Pick(o)
            is Outcome.NoSuchPerson -> ui = Ui.NoPerson(o.who, o.todo)
            is Outcome.Unclear -> missed(o.heard)
        }
    }

    private fun startText(person: Person, number: Int, say: String?) {
        val screen = Ui.ConfirmText(person, number)
        if (say != null) {
            draft = say
            ui = screen
        } else {
            askWhatToSay(screen)
        }
    }

    private fun askWhatToSay(screen: Ui.ConfirmText) {
        textTo = screen
        tries = 0
        listen(SAY, "To ${screen.person.name}")
    }

    /** The phone's Clock app runs the timer, so it rings and shows like any other. */
    private fun setTimer(seconds: Int, label: String?) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (label != null) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        runCatching { startActivity(intent) }
            .onSuccess {
                ui = Ui.TimerSet(seconds, label)
                container.uses.add(Used.ShakeTimer)
                closeSoon(4_000)
            }
            .onFailure { ui = Ui.Problem("Couldn't reach the Clock app to set the timer.") }
    }

    /** On your Alarms page, with the usual sound and no challenge. */
    private fun setAlarm(w: SpokenAlarm.Wish) {
        var id = 0
        val book = container.alarms.now { now, zone ->
            id = nextId()
            save(Alarm(id = id, hour = w.hour, minute = w.minute, days = w.days, label = w.label), now, zone, w.day)
        }
        val at = book.armed[id]?.at
        val a = book.alarm(id)
        if (at == null || a == null) {
            ui = Ui.Problem("Couldn't set that alarm.")
            return
        }
        val now = System.currentTimeMillis()
        container.uses.add(Used.ShakeAlarm)
        ui = Ui.AlarmSet(
            id, "Alarm at ${AlarmTimes.clock(a.hour, a.minute, DateFormat.is24HourFormat(this))}",
            listOfNotNull(a.label.ifBlank { null }, AlarmTimes.days(a, now, ZoneId.systemDefault()), "rings in ${AlarmTimes.until(now, at)}").joinToString(" · "),
        )
        closeSoon(8_000)
    }

    private fun showTimers() {
        runCatching { startActivity(Intent(AlarmClock.ACTION_SHOW_TIMERS)) }
        finish()
    }

    private fun addTodo(task: String) {
        lifecycleScope.launch {
            val saved = runCatching {
                container.todos.addManual(task)?.let { id -> id to container.todos.get(id) }
            }.getOrNull()
            if (saved == null) {
                ui = Ui.Problem("Couldn't save that to-do.")
                return@launch
            }
            val (id, t) = saved
            container.uses.add(Used.ShakeTodo)
            ui = Ui.Added(id, t?.title ?: task, TodoFormat.due(t?.dueAt, t?.hasTime == true, System.currentTimeMillis(), ZoneId.systemDefault()))
            closeSoon(6_000)
        }
    }

    private fun addNote(text: String) {
        val note = container.notes.add(text)
        if (note == null) {
            ui = Ui.Problem("There was nothing to save.")
            return
        }
        ui = Ui.NoteSaved(note.id, note.text)
        container.uses.add(Used.ShakeNote)
        closeSoon(6_000)
    }

    private fun undoNote(id: Long) {
        container.notes.forget(id)
        ui = Ui.Done("Removed")
        closeSoon(1_200)
    }

    private fun undo(id: Long) {
        closeJob?.cancel()
        lifecycleScope.launch {
            val ok = runCatching { container.todos.delete(id) }.isSuccess
            ui = if (ok) Ui.Done("Removed") else Ui.Problem("Couldn't remove it. It's in To-do.")
            if (ok) closeSoon(1_200)
        }
    }

    private fun closeSoon(ms: Long) {
        closeJob?.cancel()
        closeJob = lifecycleScope.launch { delay(ms); finish() }
    }

    /** Your tap on Call. Without the permission (or for 911 and the like) the Phone app opens with the number in it. */
    private fun placeCall(number: String) {
        val uri = Uri.fromParts("tel", number, null)
        container.uses.add(Used.ShakeCall)
        fun dial() {
            runCatching { startActivity(Intent(Intent.ACTION_DIAL, uri)); finish() }
                .onFailure { ui = Ui.Problem("Couldn't open the Phone app.") }
        }
        if (PeopleMatcher.digits(number).length <= 3) return dial()
        withPermission(Manifest.permission.CALL_PHONE) { ok ->
            if (!ok) return@withPermission dial()
            try {
                getSystemService(TelecomManager::class.java).placeCall(uri, Bundle())
                finish()
            } catch (_: Exception) {
                dial()
            }
        }
    }

    /** Your tap on Send. Without the permission, Messages opens with it written and you send it there. */
    private fun send(person: Person, index: Int) {
        val say = draft.trim()
        if (say.isEmpty()) return
        container.uses.add(Used.ShakeText)
        val number = person.numbers[index].number
        withPermission(Manifest.permission.SEND_SMS) { ok ->
            if (ok) sendNow(person, index, number, say) else openMessages(number, say)
        }
    }

    private fun openMessages(number: String, say: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", say))
            finish()
        }.onFailure { ui = Ui.Problem("Couldn't open Messages.") }
    }

    private fun sendNow(person: Person, index: Int, number: String, say: String) {
        ui = Ui.Sending(person.name)
        val action = "$packageName.COMMAND_SMS_SENT.${System.nanoTime()}"
        try {
            val sms = getSystemService(SmsManager::class.java)
            val parts = sms.divideMessage(say)
            var left = parts.size
            var failed = false
            smsReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    if (resultCode != Activity.RESULT_OK) failed = true
                    left--
                    if (left > 0) return
                    closeJob?.cancel()
                    if (failed) ui = Ui.NotSent(person, index, say)
                    else {
                        ui = Ui.Done("Sent to ${person.name}", say)
                        closeSoon(1_800)
                    }
                }
            }
            smsReceiver = receiver
            registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            val sent = ArrayList(parts.indices.map { i ->
                PendingIntent.getBroadcast(this, i, Intent(action).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
            })
            sms.sendMultipartTextMessage(number, null, parts, sent, null)
            closeJob?.cancel()
            closeJob = lifecycleScope.launch {
                delay(20_000)
                ui = Ui.Done("Still sending", "It's in Messages. Check there if it doesn't go through.")
            }
        } catch (_: Exception) {
            ui = Ui.NotSent(person, index, say)
        }
    }

    private fun close() {
        input.cancel()
        finish()
    }

    // --- The panel ---

    @Composable
    private fun Panel() {
        val u = ui
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(12.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .picture(LocalScreenPicture.current)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (u) {
                is Ui.Listening -> { MicDot(active = true, level = level); Spacer(Modifier.height(16.dp)); Words(u.title, u.partial?.let { "\"$it\"" } ?: u.hint) }
                is Ui.Thinking -> { CircularProgressIndicator(); Spacer(Modifier.height(16.dp)); Words("Working out what you mean", "\"${u.heard}\"") }
                is Ui.Unlock -> Words("Unlock to do it", u.heard?.let { "\"$it\"" })
                is Ui.NeedContacts -> {
                    Words("Phone Env needs your contacts", "So a name turns into a number. They're read on the phone when you ask, and never saved or sent.")
                    Buttons(
                        "Allow contacts" to {
                            withPermission(Manifest.permission.READ_CONTACTS) { ok ->
                                if (ok) heard(u.guesses) else ui = Ui.Problem("Without contacts I can still add to-dos. You can allow them in Settings → Voice.")
                            }
                        },
                        "Not now" to { close() },
                    )
                }
                is Ui.ConfirmCall -> {
                    Words("Call ${u.person?.name ?: u.number}?", null)
                    if (u.person != null) Numbers(u.person, u.person.numbers.indexOfFirst { it.number == u.number }) { ui = Ui.ConfirmCall(u.person, u.person.numbers[it].number) }
                    Buttons("Call" to { placeCall(u.number) }, "Cancel" to { close() })
                    TodoInstead()
                }
                is Ui.ConfirmText -> {
                    Words("Text ${u.person.name}?", null)
                    Numbers(u.person, u.number) { ui = Ui.ConfirmText(u.person, it) }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        label = { Text("Message") },
                    )
                    Buttons("Send" to { send(u.person, u.number) }, "Cancel" to { close() }, enabled = draft.isNotBlank())
                    Row {
                        TextButton(onClick = { askWhatToSay(u) }) { Text("Say it again") }
                        TodoInstead()
                    }
                }
                is Ui.Pick -> {
                    Words(if (u.outcome.calling) "Call who?" else "Text who?", null)
                    Spacer(Modifier.height(12.dp))
                    u.outcome.people.forEach { p ->
                        val n = PeopleMatcher.pickNumber(p, u.outcome.wanted)
                        OutlinedButton(
                            onClick = { act(if (u.outcome.calling) Outcome.Call(p, n) else Outcome.Text(p, n, u.outcome.say)) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        ) { Text("${p.name} · ${p.numbers[n].number}") }
                    }
                    TextButton(onClick = { close() }) { Text("Cancel") }
                }
                is Ui.NoPerson -> {
                    Words("No contact called \"${u.who}\"", "Want it on your to-do list instead?")
                    Buttons("Add to-do" to { addTodo(u.todo) }, "Say it again" to { startOver() })
                }
                is Ui.Added -> {
                    Words("Added to To-do", listOfNotNull(u.title, u.due).joinToString(" · "))
                    Buttons("Done" to { close() }, "Undo" to { undo(u.id) })
                }
                is Ui.NoteSaved -> {
                    Words("Saved in Notes", if (u.text.length > 160) u.text.take(160).trimEnd() + "…" else u.text)
                    Buttons("Done" to { close() }, "Undo" to { undoNote(u.id) })
                }
                is Ui.TimerSet -> {
                    Words("${SpokenTimer.say(u.seconds)} timer", listOfNotNull(u.label, "Running in your Clock app").joinToString(" · "))
                    Buttons("Done" to { close() }, "Open Clock" to { showTimers() })
                }
                is Ui.AlarmSet -> {
                    Words(u.title, u.body)
                    Buttons("Done" to { close() }, "Undo" to {
                        container.alarms.now { now, zone -> delete(u.id, now, zone) }
                        ui = Ui.Done("Removed")
                        closeSoon(1_200)
                    }, "Change" to { AlarmEditActivity.open(this@CommandActivity, u.id); close() })
                }
                is Ui.Sending -> { CircularProgressIndicator(); Spacer(Modifier.height(16.dp)); Words("Sending to ${u.name}", null) }
                is Ui.Done -> Words(u.title, u.body)
                is Ui.NotSent -> {
                    Words("It didn't send", "Open it in Messages to try from there.")
                    Buttons("Open Messages" to { openMessages(u.person.numbers[u.number].number, u.say) }, "Close" to { close() })
                }
                is Ui.GaveUp -> {
                    Words("Didn't catch that", u.heard?.let { "Heard \"$it\"" })
                    Buttons("Try again" to { startOver() }, "Close" to { close() })
                    if (u.heard != null) Row {
                        val words = CommandRules.tidy(u.heard).replaceFirstChar { it.uppercase() }
                        TextButton(onClick = { whenUnlocked { addTodo(words) } }) { Text("Add it as a to-do") }
                        TextButton(onClick = { whenUnlocked { addNote(words) } }) { Text("Make it a note") }
                    }
                }
                is Ui.Problem -> { Words(u.message, null); Buttons("Try again" to { startOver() }, "Close" to { close() }) }
                Ui.NeedMic -> {
                    Words("Phone Env needs the microphone", "So it can hear what you want done. Nothing you say leaves the phone when on-device speech is set up.")
                    Buttons(
                        "Allow microphone" to {
                            whenUnlocked { withPermission(Manifest.permission.RECORD_AUDIO) { ok -> if (ok) startOver() else ui = Ui.NeedMic } }
                        },
                        "Close" to { close() },
                    )
                }
            }
        }
    }

    @Composable
    private fun Words(title: String, body: String?) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }

    @Composable
    private fun Buttons(vararg buttons: Pair<String, () -> Unit>, enabled: Boolean = true) {
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            buttons.forEachIndexed { i, (label, action) ->
                if (i == 0) Button(onClick = action, enabled = enabled) { Text(label) } else OutlinedButton(onClick = action) { Text(label) }
            }
        }
    }

    /** Misheard as a call or text: keep it as a to-do. */
    @Composable
    private fun TodoInstead() {
        val words = heardLast ?: return
        TextButton(onClick = { addTodo(CommandRules.tidy(words).replaceFirstChar { it.uppercase() }) }) { Text("Make it a to-do") }
    }

    /** Their number, or a choice when they have more than one. */
    @Composable
    private fun Numbers(person: Person, chosen: Int, onPick: (Int) -> Unit) {
        Spacer(Modifier.height(6.dp))
        val list = person.numbers
        val n = list.getOrNull(chosen) ?: return
        Text("${n.kind.label} · ${n.number}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (list.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            list.take(3).forEachIndexed { i, p ->
                FilterChip(selected = i == chosen, onClick = { onPick(i) }, label = { Text(if (list.count { it.kind == p.kind } > 1) "${p.kind.label} …${p.number.takeLast(2)}" else p.kind.label) })
            }
        }
    }

    companion object {
        const val MAX_TRIES = 3
        /** How long the model gets before the rules' reading is used. */
        const val MODEL_WAIT_MS = 12_000L
        private const val PROMPT = "What do you need?"
        private const val EXAMPLE = "\"Add milk to my list\", \"wake me up at 7\", \"set a timer for 5 minutes\", \"call mom\", \"text Sam I'm on my way\""
        private const val SAY = "What should it say?"
        private const val HOW_LONG = "For how long?"
        private const val WHAT_NOTE = "What's the note?"
        private val HINTS = listOf("set a timer for", "wake me up at", "set an alarm for", "to-do list", "remind me to", "add to my to-do list", "make a note", "text", "call")

        fun open(context: Context) {
            runCatching {
                context.startActivity(
                    Intent(context, CommandActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
        }
    }
}
