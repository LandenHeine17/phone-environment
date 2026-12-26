package dev.landen.env.extras

import android.app.UiModeManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The last time the phone went light by itself, and what this app could see about why. */
data class WentLight(
    val at: Long,
    /** The mode that was on, and how long it had been on. */
    val mode: String,
    val sinceMode: Long,
    /** What the phone's own dark mode setting said (see [KeepDark.cause]). */
    val setting: Int,
    /** Whether the phone went back to dark. Null while that isn't known, or when nothing was tried. */
    val fixed: Boolean? = null,
) {
    fun encode() = listOf(at, sinceMode, setting, fixed ?: "", mode).joinToString("|")

    companion object {
        fun decode(s: String?): WentLight? {
            val p = s?.split('|', limit = 5)?.takeIf { it.size == 5 } ?: return null
            return WentLight(p[0].toLongOrNull() ?: return null, p[4], p[1].toLongOrNull() ?: return null, p[2].toIntOrNull() ?: return null, p[3].toBooleanStrictOrNull())
        }
    }
}

/**
 * Keeps the phone in dark mode. Phone Env never switched it to light: Samsung's own schedule, its Sleep
 * mode and other apps can, often right when the day changes. So whenever the phone turns light, this
 * turns it dark again. Needs the same laptop command as [SystemLook]; without it nothing happens.
 *
 * Android has no plain "go dark" for apps. The setting can be written, but it's only read again when car
 * mode ends, so car mode goes on and off once, in the same moment and without opening anything.
 */
class KeepDark(
    context: Context,
    private val scope: CoroutineScope,
    /** False without the laptop command and in safe mode. */
    private val mayChange: () -> Boolean,
    private val modeName: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("keep_dark", Context.MODE_PRIVATE)
    private val uiMode = app.getSystemService(UiModeManager::class.java)
    private val mutex = Mutex()
    private val tries = Tries()

    private val _on = MutableStateFlow(prefs.getBoolean(ON, true))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private val _last = MutableStateFlow(WentLight.decode(prefs.getString(LAST, null)))
    val last: StateFlow<WentLight?> = _last.asStateFlow()

    @Volatile private var modeSince = now()
    @Volatile private var wasDark = isDark(app.resources.configuration)

    /** Watches from now on, for as long as the app runs. */
    fun start() {
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = changed(isDark(newConfig))
            @Deprecated("Android asks for it")
            override fun onLowMemory() = Unit
        })
        look()
    }

    fun set(on: Boolean) {
        prefs.edit { putBoolean(ON, on) }
        _on.value = on
        if (on) { tries.forget(); look() } else scope.launch { mutex.withLock { giveScheduleBack() } }
    }

    /** A new mode is on. The phone may have been left light, or turn light in a moment. */
    fun modeChanged() {
        modeSince = now()
        tries.forget()
        look()
    }

    internal fun changed(dark: Boolean) {
        if (dark == wasDark) return
        wasDark = dark
        if (dark) return
        val seen = WentLight(now(), modeName().replace('|', ' '), (now() - modeSince).coerceAtLeast(0), setting())
        note(seen)
        look()
    }

    private fun look() {
        scope.launch { mutex.withLock { runCatching { makeDark() }.onFailure { Log.w(TAG, "couldn't keep it dark: ${it.javaClass.simpleName}") } } }
    }

    private suspend fun makeDark() {
        // Whatever turned it light gets to finish first.
        delay(SETTLE_MS)
        // Car mode moves a call to the car's screen, so it waits for the call to end.
        while (wanted() && onCall()) delay(CALL_CHECK_MS)
        if (!wanted() || inCar() || !tries.another(now())) return
        val before = setting()
        // A schedule would turn it light again tomorrow. It's remembered, and comes back when you switch this off.
        // Someone who picked Light by hand ended the schedule themselves.
        when (before) {
            in SCHEDULES -> prefs.edit(commit = true) { putInt(SCHEDULE, before) }
            UiModeManager.MODE_NIGHT_NO -> prefs.edit { remove(SCHEDULE) }
        }
        write(UiModeManager.MODE_NIGHT_YES)
        var waited = 0L
        while (!isDark() && waited < WAIT_MS) { delay(STEP_MS); waited += STEP_MS }
        // Without a note it was light before this app started, so there's nothing to add to.
        _last.value?.takeIf { it.fixed == null }?.let { note(it.copy(fixed = isDark())) }
    }

    private fun giveScheduleBack() {
        val schedule = prefs.getInt(SCHEDULE, NOT_SET)
        prefs.edit { remove(SCHEDULE) }
        // Only if it's still the way this left it.
        if (schedule in SCHEDULES && setting() == UiModeManager.MODE_NIGHT_YES && mayChange() && !inCar()) runCatching { write(schedule) }
    }

    private fun write(mode: Int) {
        Settings.Secure.putInt(app.contentResolver, SETTING, mode)
        try {
            uiMode.enableCarMode(UiModeManager.ENABLE_CAR_MODE_ALLOW_SLEEP)
        } finally {
            uiMode.disableCarMode(0)
        }
    }

    private fun wanted() = _on.value && mayChange() && !isDark()
    private fun isDark() = isDark(app.resources.configuration)
    private fun isDark(c: Configuration) = c.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun setting() = runCatching { Settings.Secure.getInt(app.contentResolver, SETTING, NOT_SET) }.getOrDefault(NOT_SET)
    /** Really in a car: leave it alone. */
    private fun inCar() = uiMode.currentModeType == Configuration.UI_MODE_TYPE_CAR
    private fun onCall() = app.getSystemService(AudioManager::class.java).mode in CALLS

    private fun note(seen: WentLight) {
        prefs.edit { putString(LAST, seen.encode()) }
        _last.value = seen
    }

    /** If something keeps turning it light again, this gives up until the next mode instead of flickering. */
    internal class Tries {
        private val at = ArrayDeque<Long>()

        @Synchronized
        fun another(now: Long): Boolean {
            while (at.isNotEmpty() && now - at.first() !in 0..WINDOW_MS) at.removeFirst()
            if (at.size >= MOST) return false
            at.addLast(now)
            return true
        }

        @Synchronized
        fun forget() = at.clear()
    }

    companion object {
        private const val TAG = "EnvKeepDark"
        private const val ON = "on"
        private const val LAST = "last"
        private const val SCHEDULE = "schedule"
        private const val SETTING = "ui_night_mode"
        private const val NOT_SET = -1
        private val SCHEDULES = setOf(UiModeManager.MODE_NIGHT_AUTO, UiModeManager.MODE_NIGHT_CUSTOM)
        private val CALLS = setOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)
        private const val SETTLE_MS = 700L
        private const val CALL_CHECK_MS = 10_000L
        private const val WAIT_MS = 5_000L
        private const val STEP_MS = 250L
        private const val WINDOW_MS = 5 * 60_000L
        private const val MOST = 3

        /** What the phone's own setting says about why it went light. */
        fun cause(setting: Int): String = when (setting) {
            UiModeManager.MODE_NIGHT_NO -> "The phone's own setting was switched to Light."
            UiModeManager.MODE_NIGHT_AUTO, UiModeManager.MODE_NIGHT_CUSTOM -> "Dark mode was on a schedule in Samsung's Settings."
            UiModeManager.MODE_NIGHT_YES -> "The phone's own setting still said Dark, so something else was on top of it, like Samsung's Sleep mode."
            else -> ""
        }
    }
}
