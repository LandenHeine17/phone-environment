package dev.landen.env.immich

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.core.SafeModeStore
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.Turns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.random.Random

data class LockState(
    /** Your photo, an album or Immich. Null leaves the lock screen to the phone. */
    val source: Backdrop? = null,
    /** How often a new one comes, in minutes. 0 = each time the screen goes off. */
    val every: Int = 60,
    val changedAt: Long = 0,
    val problem: String? = null,
    /** How long the last change took, from the screen turning off to the photo being up. */
    val took: Long = 0,
    /** The last time a change was due and didn't happen, and why. */
    val skipped: Skip? = null,
    val skippedAt: Long = 0,
) {
    val on: Boolean get() = source != null

    /** Why a change didn't happen, in Share status's words. */
    enum class Skip(val words: String) {
        SafeMode("safe mode was on"),
        NoPhotos("there was no photo on this phone to show"),
        Unreadable("the next photo couldn't be read, so the one after it gets its turn"),
        NotAllowed("the phone didn't let apps change the wallpaper"),
        Refused("Android didn't take the picture"),
    }
}

/**
 * Puts your photo on the lock screen, or one of an album's or of your Immich picks at random. It only sets the lock screen's own
 * wallpaper: the one behind Samsung's home screen is never touched. A new photo goes up the
 * moment the screen turns off, so it's there when you look next and nothing changes while you're using the phone.
 */
class LockScreen(
    context: Context,
    private val photos: ImmichPhotos,
    private val looks: ModeLooksStore,
    private val safeMode: SafeModeStore,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val power = app.getSystemService(PowerManager::class.java)
    /** The next photo, cut to the screen already. */
    private val next = File(app.cacheDir, "lock-next.jpg")
    private val busy = Mutex()
    private var watching = false

    private val _state = MutableStateFlow(
        LockState(readSource(), prefs.getInt("every", 60).takeIf { it in EVERY } ?: 60, prefs.getLong("at", 0), took = prefs.getLong("took", 0),
            skipped = LockState.Skip.entries.firstOrNull { it.name == prefs.getString("skipped", null) }, skippedAt = prefs.getLong("skipped_at", 0)),
    )
    val state: StateFlow<LockState> = _state.asStateFlow()

    /** Up to v0.1.139 it was on or off, and on meant Immich. */
    private fun readSource(): Backdrop? =
        if (!prefs.getBoolean(ON, false)) null else SOURCES.firstOrNull { it.name == prefs.getString("source", null) } ?: Backdrop.Immich

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (!isDue(_state.value, System.currentTimeMillis())) return
            // The phone would like to sleep now.
            val awake = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "env:lockscreen")?.apply { setReferenceCounted(false); acquire(20_000) }
            scope.launch(Dispatchers.IO) {
                try { change() } finally { runCatching { awake?.release() } }
            }
        }
    }

    /** Starts following the screen if this is on. */
    @Synchronized
    fun sync() {
        val on = _state.value.on
        if (on == watching) return
        if (on) app.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED) else runCatching { app.unregisterReceiver(screenOff) }
        watching = on
        if (on) scope.launch(Dispatchers.IO) {
            delay(SETTLE_MS) // the app is just starting
            busy.withLock { prepare() }
        }
    }

    /** Shows this from now on. Null stops changing it: the last photo stays until you choose another in the phone's settings. */
    fun use(source: Backdrop?) {
        prefs.edit { putBoolean(ON, source != null); if (source != null) putString("source", source.name) }
        _state.update { it.copy(source = source, problem = null) }
        sync()
        if (source != null) scope.launch(Dispatchers.IO) { change() }
    }

    /** What can show, in order. Off the main thread. */
    private fun choices(): List<Uri> = when (_state.value.source) {
        Backdrop.Photo -> listOf(looks.photoFile(ModeLooksStore.LOCK)).filter { it.exists() }.map { Uri.fromFile(it) }
        Backdrop.Album -> looks.albumPhotos(ModeLooksStore.LOCK)
        Backdrop.Immich -> photos.ready(Place.Lock)
        else -> emptyList()
    }

    /** The photo that's up, when Phone Env put it there. Off the main thread. */
    fun showing(): Uri? = choices().let { from -> shown().let { up -> from.firstOrNull { it.lastPathSegment == up } } }

    fun every(minutes: Int) {
        prefs.edit { putInt("every", minutes) }
        _state.update { it.copy(every = minutes) }
    }

    /** You picked other photos: one that isn't picked anymore goes away now, not at the next turn. */
    fun photosChanged() {
        if (_state.value.source != Backdrop.Immich) return
        scope.launch(Dispatchers.IO) {
            val now = photos.ready(Place.Lock)
            if (now.isNotEmpty() && now.none { it.lastPathSegment == shown() }) change() else busy.withLock { prepare() }
        }
    }

    /** Puts the next photo up, then gets the one after it ready. */
    suspend fun change() = busy.withLock {
        if (!_state.value.on) return@withLock
        if (safeMode.isOn) return@withLock skip(LockState.Skip.SafeMode)
        val asked = SystemClock.elapsedRealtime()
        val from = choices()
        if (from.isEmpty()) return@withLock skip(LockState.Skip.NoPhotos)
        val ready = prepared(from)
        val (turn, photo) = ready ?: pick(from, turn(), shown())
        if (ready == null && !cut(photo)) {
            prefs.edit { putLong("turn", turn) }
            return@withLock skip(LockState.Skip.Unreadable, "That photo couldn't be read. The next one gets its turn.")
        }
        val (why, problem) = put() ?: (null to null)
        if (why != null) {
            if (ready == null) next.delete()
            return@withLock skip(why, problem)
        }
        val now = System.currentTimeMillis()
        val took = SystemClock.elapsedRealtime() - asked
        prefs.edit { putLong("turn", turn); putString("shown", photo.lastPathSegment); putLong("at", now); putLong("took", took); remove(READY); remove(READY_KEY) }
        Log.i(TAG, "a new photo after $took ms, ${if (ready != null) "ready ahead" else "cut just now"}")
        _state.update { it.copy(changedAt = now, took = took, problem = null) }
        prepare()
    }

    /** Remembered for Share status. [problem] is what the Wallpaper page says about it, if that's something to know. */
    private fun skip(why: LockState.Skip, problem: String? = _state.value.problem) {
        val now = System.currentTimeMillis()
        prefs.edit { putString("skipped", why.name); putLong("skipped_at", now) }
        _state.update { it.copy(problem = problem, skipped = why, skippedAt = now) }
    }

    private fun turn() = prefs.getLong("turn", -1).takeIf { it >= 0 } ?: Random.nextLong(1_000_000)
    private fun shown() = prefs.getString("shown", null)

    /**
     * Cuts the next photo to the screen ahead of time. That's the slow part, so when the screen turns off the
     * photo only has to be handed over, and it's there even if you turn the screen right back on. Holding [busy].
     */
    private fun prepare() {
        val s = _state.value
        // One photo of yours doesn't take turns.
        if (!s.on || s.source == Backdrop.Photo || safeMode.isOn) return
        val from = choices()
        if (from.isEmpty() || prepared(from) != null) return
        prefs.edit { remove(READY); remove(READY_KEY) }
        val (turn, photo) = pick(from, turn(), shown())
        if (cut(photo)) prefs.edit { putLong(READY_TURN, turn); putString(READY, photo.toString()); putString(READY_KEY, key(photo)) } else next.delete()
    }

    /** The photo that was cut ahead and its turn, unless it may not show anymore, or changed since. */
    private fun prepared(from: List<Uri>): Pair<Long, Uri>? {
        val ready = prefs.getString(READY, null) ?: return null
        val photo = from.firstOrNull { it.toString() == ready } ?: return null
        if (!next.exists() || key(photo) != prefs.getString(READY_KEY, null) || (from.size > 1 && photo.lastPathSegment == shown())) return null
        return prefs.getLong(READY_TURN, 0) to photo
    }

    /** A new album copied in uses the same file names, and an unfolded phone has another screen. */
    private fun key(photo: Uri): String = "${if (photo.scheme == "file") File(photo.path!!).lastModified() else 0}|${size()}"

    private fun size(): Pair<Int, Int> = looks.screenSize.let { (w, h) -> minOf(w, h) to maxOf(w, h) }

    private fun cut(photo: Uri): Boolean = size().let { (w, h) -> looks.photos.saveCut(photo, next, w, h) }

    /** What went wrong, and how the Wallpaper page says it. Null when the photo is up. */
    private fun put(): Pair<LockState.Skip, String>? {
        val wm = WallpaperManager.getInstance(app)
        if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) return LockState.Skip.NotAllowed to "This phone doesn't let apps change the wallpaper right now."
        return try {
            val id = next.inputStream().use { wm.setStream(it, null, false, WallpaperManager.FLAG_LOCK) }
            if (id == 0) LockState.Skip.Refused to "Android didn't take the picture. Try again." else null
        } catch (e: Exception) {
            Log.w(TAG, "couldn't set it: ${e.javaClass.simpleName}")
            LockState.Skip.Refused to "Android didn't take the picture (${e.javaClass.simpleName})."
        }
    }

    companion object {
        const val PREFS = "lock_screen"
        const val ON = "on"
        private const val TAG = "EnvLockScreen"
        private const val READY = "ready"
        private const val READY_KEY = "ready_key"
        private const val READY_TURN = "ready_turn"
        private const val SETTLE_MS = 8_000L
        val EVERY = listOf(0, 15, 60, 1440)
        private val SOURCES = listOf(Backdrop.Photo, Backdrop.Album, Backdrop.Immich)

        /** One photo only goes up again if it didn't work the last time. */
        fun isDue(s: LockState, now: Long): Boolean = s.on && if (s.source == Backdrop.Photo) s.problem != null else (s.every == 0 || now < s.changedAt || now - s.changedAt >= s.every * 60_000L)

        /** The next turn and its photo, never the one that's up unless it's the only one. */
        fun pick(from: List<Uri>, turn: Long, shown: String?): Pair<Long, Uri> {
            var t = turn + 1
            if (from.size > 1 && from[Turns.at(t, from.size)].lastPathSegment == shown) t++
            return t to from[Turns.at(t, from.size)]
        }
    }
}
