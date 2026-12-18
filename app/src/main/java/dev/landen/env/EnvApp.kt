package dev.landen.env

import android.app.Application
import dev.landen.env.core.AppContainer

class EnvApp : Application() {
    /** Manual DI: one container, built lazily so nothing slow runs before Home draws. */
    val container: AppContainer by lazy { AppContainer(this) }
}
