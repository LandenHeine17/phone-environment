package dev.landen.env.alarms.ring

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.landen.env.alarms.AlarmBook
import dev.landen.env.alarms.AlarmScheduler
import dev.landen.env.alarms.AlarmStore
import dev.landen.env.alarms.Ring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Rings. A foreground service of the kind Android keeps for alarm clocks, in its own process, so neither a
 * crash on Home nor a full memory stops it. What rings is always read from [AlarmStore]: if Android ends
 * this anyway, the next start carries on where it was.
 */
class RingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: AlarmStore
    private lateinit var ringer: Ringer
    private lateinit var audio: AudioManager
    private lateinit var power: PowerManager
    private var wake: PowerManager.WakeLock? = null
    private var loop: Job? = null
    private var now: Ring? = null
    private var callSince = 0L
    private var awaySince = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = AlarmStore.get(this)
        ringer = Ringer(this, store)
        audio = getSystemService(AudioManager::class.java)
        power = getSystemService(PowerManager::class.java)
        running = true
        RingState.follow = { tick() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val book = store.reload()
        // First of all: Android ends an app that starts one of these and doesn't show its notification.
        val shown = runCatching {
            startForeground(AlarmNotes.RINGING, note(book), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        }.onFailure { Log.w(TAG, "couldn't go to the foreground: ${it.javaClass.simpleName}") }.isSuccess
        if (!shown) runCatching { AlarmNotes.post(this, AlarmNotes.RINGING, note(book)) }
        if (loop == null) loop = scope.launch { follow() }
        return START_STICKY
    }

    /** The notification sits under the ringing screen while that's up. */
    private fun note(b: AlarmBook) = AlarmNotes.ringing(this, b, RingState.showing).also { under = RingState.showing }
    private var under = false

    private suspend fun follow() {
        scope.launch { store.book.collect { onBook(it) } }
        while (scope.isActive) {
            tick()
            delay(TICK)
        }
    }

    private fun onBook(b: AlarmBook) {
        val ring = b.ringing.firstOrNull()
        val alarm = ring?.let { b.alarm(it.id) }
        if (ring == null || alarm == null) {
            Log.i(TAG, "quiet again")
            now = null
            end()
            return
        }
        AlarmNotes.update(this, b)
        if (ring == now) return
        val sameOne = now?.id == ring.id
        val fresh = now == null
        // You were already turning it off while it was snoozed: it stays silent and you go on where you are.
        val going = Challenges.isFor(ring.id) && RingState.quiet()
        now = ring
        Log.i(TAG, "ringing ${ring.id}, round ${ring.rounds + 1}, ${b.ringing.size} in line")
        if (wake == null) wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneenv:alarm").apply { setReferenceCounted(false) }
        wake?.acquire(WAKE_MS)
        if (!going) {
            if (!sameOne) Challenges.reset(ring.id)
            RingState.hush.reset()
        }
        // Android ended this process in the middle: how long it had been silent is lost, so it rings for a bit at least.
        val over = System.currentTimeMillis() - ring.since - AlarmBook.ROUND
        silence = if (fresh && over in -AT_LEAST..5 * AT_LEAST) over + AT_LEAST else 0
        lastTick = 0
        wasQuiet = false
        backAt = 0
        ringer.start(alarm)
        AlarmNotes.post(this, AlarmNotes.RINGING, note(b))
        AlarmScheduler.keepRinging(this, true)
        // The same turn of ringing as the last one this remembers, in a new process: that one was cut off.
        // Written at once: with the phone out of memory, this process can be ended again any moment.
        val turn = "${ring.id} ${ring.since}"
        val last = AlarmPrefs.of(this)
        if (last.getString(TURN, null) != turn) last.edit().putString(TURN, turn).commit()
        else if (fresh && !ring.test) store.now { t, _ -> cutOff(t) }
        RingActivity.show(this)
        awaySince = 0
        tick()
    }

    private fun tick() {
        val ring = now ?: return
        val at = System.currentTimeMillis()
        val clock = SystemClock.elapsedRealtime()
        val quiet = RingState.quiet()
        // Its turn of ringing doesn't run out while you do a challenge.
        if (quiet && lastTick != 0L) silence += clock - lastTick
        lastTick = clock
        if (quiet != wasQuiet) {
            wasQuiet = quiet
            backAt = if (quiet) 0 else clock
            Log.i(TAG, if (quiet) "silent for a challenge" else "sound back")
        }
        if (at - ring.since - silence > AlarmBook.ROUND && !quiet) {
            Log.i(TAG, "nobody there")
            store.now { t, _ -> nobodyThere(ring.id, t) }
            return
        }
        if (clock - lastKept > KEPT_MS) {
            lastKept = clock
            AlarmScheduler.keepRinging(this, true)
            wake?.acquire(WAKE_MS)
        }
        val calling = when (audio.mode) {
            AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE -> true
            else -> false
        }
        callSince = if (!calling) 0 else if (callSince == 0L) clock else callSince
        val emergency = RingState.emergencyUntil > clock
        val share = when {
            emergency -> 0f
            quiet -> 0f
            calling && clock - callSince < Loudness.CALL_QUIET_MS -> Loudness.CALL
            backAt != 0L -> Loudness.back(clock - backAt)
            else -> 1f
        }
        ringer.level(share, buzz = !emergency && !quiet)
        if (RingState.showing && !under) AlarmNotes.post(this, AlarmNotes.RINGING, note(store.book.value))
        // You went somewhere else on the phone: the alarm comes back up. Not over a call or the emergency dialer, and not with the screen off (it's still there when the screen comes on).
        val away = !RingState.showing && power.isInteractive && !calling && !emergency
        awaySince = if (!away) 0 else if (awaySince == 0L) clock else awaySince
        if (away && clock - awaySince > 1_500) {
            awaySince = clock
            if (under) AlarmNotes.post(this, AlarmNotes.RINGING, note(store.book.value))
            RingActivity.show(this)
        }
    }

    private var lastKept = 0L
    /** How long this ring has been silent for challenges, in ms. */
    private var silence = 0L
    private var lastTick = 0L
    private var wasQuiet = false
    private var backAt = 0L

    private fun end() {
        ringer.stop()
        AlarmScheduler.keepRinging(this, false)
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        AlarmNotes.update(this, store.book.value)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        RingState.follow = null
        scope.cancel()
        ringer.stop()
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
        // Something else is still due (Android stopped us, or one came in just now): the check that's set brings it back.
        if (store.book.value.ringing.isNotEmpty()) AlarmScheduler.keepRinging(this, true)
    }

    companion object {
        private const val TAG = "EnvAlarms"
        private const val TICK = 500L
        private const val TURN = "turn"
        private const val AT_LEAST = 2 * 60_000L
        /** How often the check that brings it back is put off, while it's still there to do so. */
        private const val KEPT_MS = 5_000L
        /** Renewed with it. */
        private const val WAKE_MS = 5 * 60_000L
        @Volatile private var running = false

        /** Rings if something should, and brings the quiet notifications (snoozed, missed) up to date. From any process. */
        fun follow(context: Context, book: AlarmBook) {
            if (book.ringing.isEmpty()) {
                AlarmNotes.update(context, book)
                return
            }
            // If the start below is refused, this tries again in a moment.
            AlarmScheduler.keepRinging(context, true)
            runCatching { context.startForegroundService(Intent(context, RingService::class.java)) }.onFailure {
                Log.w(TAG, "couldn't start ringing: ${it.javaClass.simpleName}")
                runCatching { AlarmNotes.post(context, AlarmNotes.RINGING, AlarmNotes.ringing(context, book)) }
            }
        }
    }
}

/** What the ringing screen and the service tell each other. Same process, so it's just memory. */
object RingState {
    /** The ringing screen is up. */
    @Volatile var showing = false
        set(on) { field = on; if (!on) hiddenAt = SystemClock.elapsedRealtime() }
    @Volatile private var hiddenAt = 0L
    /** Silence for a challenge. */
    val hush = Hush()
    /** Set by the service, to follow right away instead of at its next look. */
    var follow: (() -> Unit)? = null
    /** You opened the emergency dialer (elapsed time). */
    @Volatile var emergencyUntil = 0L

    /** Silent now? Only with the challenge on the screen; the moment it takes to turn the phone sideways doesn't count. */
    fun quiet(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return (showing || now - hiddenAt < 1_000) && hush.quiet(now)
    }

    fun change(change: Hush.(Long) -> Unit) {
        val before = quiet()
        hush.change(SystemClock.elapsedRealtime())
        if (quiet() != before) follow?.invoke()
    }
}

/** How far you are with the ringing alarm's challenges. Kept while its screen comes and goes. */
object Challenges {
    private var id = 0
    @Volatile var finished = 0
        private set
    /** Challenges you swapped for math, by their place. */
    val swapped = HashSet<Int>()

    fun reset(ring: Int) { id = ring; finished = 0; swapped.clear() }
    fun of(ring: Int) { if (id != ring) reset(ring) }
    fun isFor(ring: Int) = id == ring
    fun finish() { finished++ }
}
