package dev.landen.env.immich

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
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
) {
    val on: Boolean get() = source != null
}

/**
 * Puts your photo on the lock screen, or one of an album's or of your Immich picks at random. It only sets the lock screen's own
 * wallpaper: the one behind Samsung's home screen is never touched. A new photo goes up just after the
 * screen turns off, so it's there when you look next and nothing changes while you're using the phone.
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
    private val cut = File(app.cacheDir, "lock-screen.jpg")
    private val busy = Mutex()
    private var watching = false

    private val _state = MutableStateFlow(
        LockState(readSource(), prefs.getInt("every", 60).takeIf { it in EVERY } ?: 60, prefs.getLong("at", 0)),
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
                try { change(whileOff = true) } finally { runCatching { awake?.release() } }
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
    fun showing(): Uri? = choices().let { from -> prefs.getString("shown", null).let { up -> from.firstOrNull { it.lastPathSegment == up } } }

    fun every(minutes: Int) {
        prefs.edit { putInt("every", minutes) }
        _state.update { it.copy(every = minutes) }
    }

    /** You picked other photos: one that isn't picked anymore goes away now, not at the next turn. */
    fun photosChanged() {
        if (_state.value.source != Backdrop.Immich) return
        scope.launch(Dispatchers.IO) {
            val now = photos.ready(Place.Lock)
            if (now.isNotEmpty() && now.none { it.lastPathSegment == prefs.getString("shown", null) }) change()
        }
    }

    suspend fun change(whileOff: Boolean = false) = busy.withLock {
        if (!_state.value.on || safeMode.isOn) return@withLock
        val from = choices()
        if (from.isEmpty()) return@withLock
        if (whileOff) {
            // Turned on again right away: leave it for the next time.
            delay(1_200)
            if (power?.isInteractive == true) return@withLock
        }
        val (turn, next) = pick(from, prefs.getLong("turn", Random.nextLong(1_000_000)), prefs.getString("shown", null))
        val problem = put(next)
        if (problem == null) {
            val now = System.currentTimeMillis()
            prefs.edit { putLong("turn", turn); putString("shown", next.lastPathSegment); putLong("at", now) }
            _state.update { it.copy(changedAt = now, problem = null) }
        } else _state.update { it.copy(problem = problem) }
    }

    private fun put(photo: Uri): String? {
        val wm = WallpaperManager.getInstance(app)
        if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) return "This phone doesn't let apps change the wallpaper right now."
        return try {
            val (w, h) = looks.screenSize
            if (!looks.photos.saveCut(photo, cut, minOf(w, h), maxOf(w, h))) return "That photo couldn't be read. The next one gets its turn."
            val id = cut.inputStream().use { wm.setStream(it, null, false, WallpaperManager.FLAG_LOCK) }
            if (id == 0) "Android didn't take the picture. Try again." else null
        } catch (e: Exception) {
            Log.w("EnvLockScreen", "couldn't set it: ${e.javaClass.simpleName}")
            "Android didn't take the picture (${e.javaClass.simpleName})."
        } finally {
            cut.delete()
        }
    }

    companion object {
        const val PREFS = "lock_screen"
        const val ON = "on"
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
