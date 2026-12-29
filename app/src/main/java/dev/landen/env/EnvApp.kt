package dev.landen.env

import android.app.Application
import androidx.work.Configuration
import dev.landen.env.alarms.ring.ScreenUp
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ProblemLog
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import dev.landen.env.immich.LockScreen

class EnvApp : Application(), Configuration.Provider {
    /** Manual DI: one container, built lazily so nothing slow runs before Home draws. */
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // The model runs in its own ":extract" process. That process only runs batches: no crash
        // counting toward safe mode (a model problem must never pause the Feed) and no edge handle.
        // Alarms ring in ":alarm", which also has to work before the phone's first unlock, when
        // nothing below can be read yet.
        if (Application.getProcessName() != packageName) return
        // If the app crashes, "take over the shade" turns itself off before the process dies,
        // so a broken build can never leave notifications being cleared.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        // Every crash is noted (class + line, never text), and 3 crashes in 2 minutes turn on safe mode.
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { SettingsStore(this).turnOffTakeoverNow("the app crashed") }
            runCatching { ProblemLog(this).add("crash (${thread.name})", error, sync = true) }
            runCatching { SafeModeStore(this).recordCrash() }
            previous?.uncaughtException(thread, error)
        }
        // If the edge handle is on, start it (it hides itself if the permission is gone).
        runCatching {
            if (getSharedPreferences("env_settings", MODE_PRIVATE).getBoolean("feed_handle", false)) container.edgeHandle.sync()
        }
        // Gray, the status bar and animation speed follow the mode, also while another app is open.
        runCatching { container.followSystemLook() }
        // The lock screen's next photo goes up when the screen turns off.
        runCatching {
            if (getSharedPreferences(LockScreen.PREFS, MODE_PRIVATE).getBoolean(LockScreen.ON, false)) container.lockScreen.sync()
        }
        // While an alarm's screen is up, the strip and the shake commands stay out of its way.
        ScreenUp.follow(this) { up ->
            runCatching { container.twist.alarmShowing = up }
            runCatching { container.edgeHandle.screenVisible("alarm", up) }
        }
        // Voice launch and shake commands: watch for twists and shakes while the screen is on (on unless turned off).
        runCatching {
            val prefs = getSharedPreferences("env_settings", MODE_PRIVATE)
            if (prefs.getBoolean("voice_twist", true) || prefs.getBoolean("voice_shake", true)) container.twist.sync()
        }
    }

    // WorkManager starts on demand (not at app start), so it never slows Home down.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
