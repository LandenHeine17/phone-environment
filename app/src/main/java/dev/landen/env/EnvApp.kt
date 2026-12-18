package dev.landen.env

import android.app.Application
import androidx.work.Configuration
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SettingsStore

class EnvApp : Application(), Configuration.Provider {
    /** Manual DI: one container, built lazily so nothing slow runs before Home draws. */
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // If the app crashes, "take over the shade" turns itself off before the process dies,
        // so a broken build can never leave notifications being cleared.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { SettingsStore(this).turnOffTakeoverNow("the app crashed") }
            previous?.uncaughtException(thread, error)
        }
    }

    // WorkManager starts on demand (not at app start), so it never slows Home down.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
