package dev.landen.env.alarms.ring

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.alarms.Alarm
import dev.landen.env.alarms.AlarmStore
import dev.landen.env.alarms.AlarmTimes
import dev.landen.env.alarms.Challenge
import dev.landen.env.alarms.SavedCode
import dev.landen.env.alarms.challenge.BigButton
import dev.landen.env.alarms.challenge.CantDoThis
import dev.landen.env.alarms.challenge.ChallengeScreen
import dev.landen.env.alarms.challenge.whyNot
import dev.landen.env.core.theme.EnvTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * The ringing alarm on the whole screen, over the lock screen too. Back, Home and the volume keys don't
 * get rid of it: it's turned off here, after its challenges when it has any. Also shows a challenge to
 * try out, and ends a snooze early. In the ":alarm" process, and it works before the phone's first unlock.
 */
class RingActivity : ComponentActivity() {
    private lateinit var store: AlarmStore
    /** A challenge being tried from the editor. Nothing rings. */
    private var trying by mutableStateOf<Challenge?>(null)
    /** Turning off a snoozed alarm. */
    private var nap by mutableIntStateOf(0)
    /** Working through the challenges. */
    private var started by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AlarmStore.get(this)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The Feed's strip and other apps' floating things stay out of the way.
        runCatching { window.setHideOverlayWindows(true) }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        read(intent)
        setContent { EnvTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).background(sky())) { Show() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A real alarm wins over one you were trying.
        read(intent)
    }

    private fun read(i: Intent) {
        val ringing = store.reload().ringing.isNotEmpty()
        val next = if (ringing) null else i.getStringExtra(TRY)?.let { runCatching { Challenge.fromJson(JSONObject(it)) }.getOrNull() }
        if (next != null || ringing && trying != null) started = false
        trying = next
        nap = if (ringing) 0 else i.getIntExtra(NAP, 0)
        setTurnScreenOn(ringing)
    }

    @Composable
    private fun Show() {
        val book by store.book.collectAsStateWithLifecycle()
        val ring = book.ringing.firstOrNull()
        val tried = trying
        // The alarm this is about: the one that rings, or one you're turning off while it's snoozed.
        val about = ring?.id ?: nap.takeIf { tried == null && book.nap(it) != null }
        when {
            about != null -> {
                val alarm = book.alarm(about)
                // The next one in line starts from its own first screen. A snooze that ends while you're at it changes nothing.
                if (ring != null) LaunchedEffect(about) { Challenges.of(about); if (Challenges.finished == 0 && !RingState.quiet()) started = false }
                else LaunchedEffect(about) { Challenges.reset(about); RingState.change { reset() } }
                // Its first screen is never silent, however you got back to it.
                LaunchedEffect(started) { if (!started) RingState.change { close() } }
                BackHandler { if (ring != null) started = false else finish() }
                when {
                    alarm == null -> if (ring == null) LaunchedEffect(Unit) { finish() }
                    started && alarm.challenges.isNotEmpty() -> key(about) { Steps(alarm, book.codes, onOver = { store.now { now, _ -> done(about, now) } }) }
                    ring != null -> key(about) {
                        Ringing(
                            alarm, due = ring.due, more = book.ringing.size - 1, test = ring.test,
                            snoozeLeft = if (!book.canSnooze(ring)) null else if (alarm.snoozes == 0) "" else " · ${alarm.snoozes - ring.snoozes} left",
                            onSnooze = { store.now { now, _ -> snooze(about, now) } },
                            onOff = { if (alarm.challenges.isEmpty()) store.now { now, _ -> done(about, now) } else started = true },
                            onEmergency = ::emergency,
                        )
                    }
                    else -> Snoozed(alarm, book.nap(about)?.until ?: 0, onOff = { if (alarm.challenges.isEmpty()) store.now { now, _ -> done(about, now) } else started = true }, onBack = ::finish)
                }
            }
            tried != null -> {
                BackHandler { finish() }
                key(tried) { One(tried, book.codes, title = "Trying it out", swapFor = null, onSwap = {}, closing = "Close" to ::finish) { Toast.makeText(this, "Done. That's how it turns off.", Toast.LENGTH_SHORT).show(); finish() } }
            }
            else -> LaunchedEffect(Unit) { finish() }
        }
    }

    /** The alarm's challenges, one after the other. */
    @Composable
    private fun Steps(alarm: Alarm, codes: List<SavedCode>, onOver: () -> Unit) {
        var at by remember { mutableIntStateOf(Challenges.finished) }
        var swaps by remember { mutableIntStateOf(0) }
        val list = alarm.challenges
        if (at >= list.size) {
            LaunchedEffect(Unit) { onOver() }
            return
        }
        val c = remember(at, swaps) { if (at in Challenges.swapped) Challenge.INSTEAD else list[at] }
        key(at, swaps) {
            LaunchedEffect(Unit) { RingState.change { open("$at ${c.kind}", c.kind, it) } }
            One(
                c, codes,
                title = if (list.size > 1) "Challenge ${at + 1} of ${list.size}" else alarm.label.ifBlank { "Wake up" },
                swapFor = Challenge.INSTEAD.takeIf { c.kind != Challenge.Kind.Math },
                onSwap = { Challenges.swapped += at; swaps++ },
                closing = "Emergency call" to ::emergency,
            ) { Challenges.finish(); at = Challenges.finished }
        }
    }

    /** One challenge with its frame. [swapFor] is what you can do instead, so nothing can trap you. */
    @Composable
    private fun One(c: Challenge, codes: List<SavedCode>, title: String, swapFor: Challenge?, onSwap: () -> Unit, closing: Pair<String, () -> Unit>, onDone: () -> Unit) {
        val live = trying == null
        val ringing = store.book.collectAsStateWithLifecycle().value.ringing.isNotEmpty()
        var stuck by remember { mutableStateOf(whyNot(this, c)) }
        var asking by remember { mutableStateOf(false) }
        LaunchedEffect(stuck) { stuck?.let { if (live) RingState.change { now -> this.stuck(now) }; Log.i("EnvAlarms", "challenge ${c.kind.name} can't run here") } }
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = if (live) 2.dp else 12.dp))
            if (live) SoundBack(ringing, if (stuck == null) "Keep going and it goes quiet again." else "Do the math and it goes quiet again.")
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val why = stuck
                if (why == null) ChallengeScreen(c, codes, onBusy = { if (live) RingState.change { now -> progress(c.kind, now) } }, onStuck = { stuck = it }, onDone = onDone)
                else Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("${c.kind.title} can't run right now", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(why, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    if (swapFor != null) BigButton("Do ${swapFor.count} math problems", onClick = onSwap)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (swapFor != null && stuck == null) CantDoThis("Can't do this one?") { asking = true }
                CantDoThis(closing.first, closing.second)
            }
        }
        if (asking && swapFor != null) AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Do math instead?") },
            text = { Text("${swapFor.count} problems, and the alarm is off.") },
            confirmButton = { TextButton(onClick = { asking = false; onSwap() }) { Text("Do the math") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep trying") } },
        )
    }

    /** Opens the phone's emergency dialer, which works without unlocking. The alarm is silent for a minute and through any call. */
    private fun emergency() {
        RingState.emergencyUntil = SystemClock.elapsedRealtime() + 60_000
        val dialer = Intent("com.android.phone.EmergencyDialer.DIAL").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        if (runCatching { startActivity(dialer) }.isSuccess) return
        // No such screen on this phone: the normal dialer, after the lock screen, which has its own emergency button.
        val km = getSystemService(KeyguardManager::class.java)
        val dial = { runCatching { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit }
        if (km?.isKeyguardLocked == true) km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() = dial() }) else dial()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && trying == null && started) RingState.change { touch(it) }
        return super.dispatchTouchEvent(e)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean = when (e.keyCode) {
        // Half asleep, these are the first thing you'd press.
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> store.book.value.ringing.isNotEmpty() || super.dispatchKeyEvent(e)
        else -> super.dispatchKeyEvent(e)
    }

    override fun onStart() {
        super.onStart()
        RingState.showing = true
        ScreenUp.tell(this, true)
    }

    override fun onStop() {
        super.onStop()
        RingState.showing = false
        ScreenUp.tell(this, false)
        if (trying != null && !isChangingConfigurations) finish()
    }

    companion object {
        private const val TRY = "try"
        private const val NAP = "nap"

        fun intent(context: Context, nap: Int = 0): Intent = Intent(context, RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            .apply { if (nap != 0) putExtra(NAP, nap) }

        fun tryOut(context: Context, c: Challenge) {
            runCatching { context.startActivity(intent(context).putExtra(TRY, c.toJson().toString())) }
        }

        /** Straight onto the screen. Android allows it for the Home app, and for one that may display over others; the notification's full screen covers the rest. */
        internal fun show(context: Context) {
            runCatching { context.startActivity(intent(context)) }.onFailure { Log.w("EnvAlarms", "couldn't show the screen: ${it.javaClass.simpleName}") }
        }
    }
}

/** A dawn glow from the bottom. */
@Composable
private fun sky(): Brush = Brush.verticalGradient(
    0f to Color.Transparent,
    0.55f to MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
    1f to MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
)

/** Says that the sound is about to come back, and how to keep it away. Keeps its line when there's nothing to say, so nothing jumps. */
@Composable
private fun SoundBack(ringing: Boolean, back: String) {
    var left by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { while (true) { left = RingState.hush.left(SystemClock.elapsedRealtime()); delay(250) } }
    val ms = left
    Text(
        when {
            !ringing || ms == null || ms > Hush.WARN -> ""
            ms == 0L -> back
            else -> "Still there? The sound comes back in ${(ms + 999) / 1000}."
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, minLines = 1, maxLines = 1,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** The first screen of a ringing alarm. */
@Composable
internal fun Ringing(a: Alarm, due: Long, more: Int, test: Boolean, snoozeLeft: String?, onSnooze: () -> Unit, onOff: () -> Unit, onEmergency: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); now = System.currentTimeMillis() } }
    val h24 = DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
    val zone = ZoneId.systemDefault()
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(72.dp))
            Text(Instant.ofEpochMilli(now).atZone(zone).format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)), style = MaterialTheme.typography.titleLarge, color = scheme.onSurfaceVariant)
            Text(
                AlarmTimes.clock(now, h24, zone),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 76.sp, lineHeight = 84.sp),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
            )
            Spacer(Modifier.height(12.dp))
            Text(a.label.ifBlank { "Alarm" }, style = MaterialTheme.typography.headlineMedium, color = scheme.primary, textAlign = TextAlign.Center)
            val under = listOfNotNull(
                if (test) "Just trying it out" else null,
                if (!test && now - due > 90_000) "Set for ${AlarmTimes.clock(a.hour, a.minute, h24)}" else null,
                if (more > 0) (if (more == 1) "1 more alarm after this" else "$more more alarms after this") else null,
            ).joinToString(" · ")
            if (under.isNotEmpty()) Text(under, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (snoozeLeft != null) FilledTonalButton(onClick = onSnooze, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), shape = RoundedCornerShape(28.dp)) {
                Text("Snooze ${a.snooze} min$snoozeLeft", style = MaterialTheme.typography.titleLarge)
            }
            if (a.challenges.isNotEmpty()) Text(a.challenges.joinToString(", then ") { ChallengeWords.short(it) }, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
            BigButton(if (a.challenges.isEmpty()) "Turn off" else "Start the challenge", onClick = onOff)
            TextButton(onClick = onEmergency) { Text("Emergency call", color = scheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Snoozed(a: Alarm, until: Long, onOff: () -> Unit, onBack: () -> Unit) {
    val h24 = DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(a.label.ifBlank { "Alarm" }, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        Text("Rings again at ${AlarmTimes.clock(until, h24, ZoneId.systemDefault())}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(vertical = 16.dp))
        BigButton(if (a.challenges.isEmpty()) "Turn it off" else "Start the challenge", onClick = onOff)
        TextButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) { Text("Leave it on") }
    }
}

/** How a challenge is said in a few words. */
object ChallengeWords {
    private val LEVELS = listOf("easy", "medium", "hard")

    fun short(c: Challenge): String = when (c.kind) {
        Challenge.Kind.Math -> if (c.count == 1) "1 math problem" else "${c.count} math problems"
        Challenge.Kind.Shake -> "${c.count} shakes"
        Challenge.Kind.Scan -> "scan a code"
        Challenge.Kind.PushUps -> if (c.count == 1) "1 push-up" else "${c.count} push-ups"
    }

    fun full(c: Challenge, codes: List<SavedCode>): String = when (c.kind) {
        Challenge.Kind.Math, Challenge.Kind.Shake -> "${short(c)}, ${LEVELS[c.level]}"
        Challenge.Kind.Scan -> codes.firstOrNull { it.id == c.code }?.name ?: "No code picked yet"
        Challenge.Kind.PushUps -> short(c)
    }
}
