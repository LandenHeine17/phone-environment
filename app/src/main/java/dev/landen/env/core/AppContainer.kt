package dev.landen.env.core

import android.content.Context
import dev.landen.env.cards.CalendarSource
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.WeatherRepository
import dev.landen.env.data.EnvDatabase
import dev.landen.env.home.IconCache
import dev.landen.env.home.LauncherAppRepository
import dev.landen.env.home.PinStore
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.EnvNotificationListener
import dev.landen.env.notifications.FeedRepository
import dev.landen.env.notifications.LiveNotifications
import dev.landen.env.notifications.NotificationActions
import dev.landen.env.notifications.NotificationExtractor
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob

/**
 * Everything the app shares, wired by hand. Everything is lazy: Home's startup path builds the
 * app list and pins only. The database opens the first time the Feed or the listener needs it,
 * so Home opens even if the database is broken.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the process. SupervisorJob so one failure doesn't cancel the rest. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Notifications are saved one at a time, in order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val ingestScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    val apps: LauncherAppRepository by lazy {
        LauncherAppRepository(appContext, appScope).also { it.start() }
    }

    val icons: IconCache by lazy {
        val sizePx = (appContext.resources.displayMetrics.density * 48).toInt()
        IconCache(apps, sizePx).also { cache -> apps.onAppsChanged = { cache.clear() } }
    }

    val pins: PinStore by lazy { PinStore(appContext) }

    val updates: UpdateManager by lazy { UpdateManager(appContext, appScope) }

    // --- M2/M3: notifications ---

    val settings: SettingsStore by lazy { SettingsStore(appContext) }
    val health: ListenerHealth by lazy { ListenerHealth(appContext) }
    val db: EnvDatabase by lazy { EnvDatabase.build(appContext) }
    val extractor: NotificationExtractor by lazy { NotificationExtractor(appContext.packageManager) }
    val live: LiveNotifications by lazy { LiveNotifications() }
    val codes: CodeStore by lazy { CodeStore(appContext, appScope) }

    /** The running listener, while connected (used to clear originals). */
    @Volatile var listener: EnvNotificationListener? = null

    private val handlers by lazy { Handlers(lockPartyPackage = ::lockPartyPackage) }

    val pipeline: Pipeline by lazy {
        Pipeline(handlers, denylist = { settings.current.denylist }, userRules = { settings.current.userRules })
    }

    val feedRepository: FeedRepository by lazy { FeedRepository({ db }, pipeline, codes) }

    // --- M4: acting on notifications ---

    val actions: NotificationActions by lazy {
        NotificationActions(appContext, live, launchPackage = ::launchPackage)
    }

    // --- M5: Home cards ---

    val calendar: CalendarSource by lazy { CalendarSource(appContext) }
    val weather: WeatherRepository by lazy { WeatherRepository(appContext, settings) }
    val music: MusicController by lazy {
        MusicController(appContext, EnvNotificationListener.componentName(appContext))
    }

    /** Lock Party's package: set by hand, or found by its app name. */
    fun lockPartyPackage(): String? {
        settings.current.lockPartyPackage?.let { return it }
        return apps.apps.value.firstOrNull { app ->
            val l = app.label.lowercase().replace(" ", "")
            l.contains("lockparty")
        }?.packageName
    }

    /** Opens an app by package through LauncherApps, so Lock Party still sees it. */
    fun launchPackage(pkg: String): Boolean {
        val entry = apps.apps.value.firstOrNull { it.packageName == pkg && !it.isWorkProfile }
            ?: apps.apps.value.firstOrNull { it.packageName == pkg }
            ?: return false
        return apps.launch(entry.key)
    }
}
