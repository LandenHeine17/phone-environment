package dev.landen.env.core

import android.content.Context
import dev.landen.env.home.IconCache
import dev.landen.env.home.LauncherAppRepository
import dev.landen.env.home.PinStore
import dev.landen.env.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Everything the app shares, wired by hand. Nothing here touches a database:
 * Home has to open even if the rest of the app is broken.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the process. SupervisorJob so one failure doesn't cancel the rest. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val apps: LauncherAppRepository by lazy {
        LauncherAppRepository(appContext, appScope).also { it.start() }
    }

    val icons: IconCache by lazy {
        val sizePx = (appContext.resources.displayMetrics.density * 48).toInt()
        IconCache(apps, sizePx).also { cache -> apps.onAppsChanged = { cache.clear() } }
    }

    val pins: PinStore by lazy { PinStore(appContext) }

    val updates: UpdateManager by lazy { UpdateManager(appContext, appScope) }
}
