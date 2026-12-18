package dev.landen.env

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.landen.env.cards.Schedules
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.debug.InjectorScreen
import dev.landen.env.debug.RawLogScreen
import dev.landen.env.feed.DismissedScreen
import dev.landen.env.feed.FeedScreen
import dev.landen.env.feed.FeedViewModel
import dev.landen.env.home.HomeBanner
import dev.landen.env.home.HomeCards
import dev.landen.env.home.HomeScreen
import dev.landen.env.home.HomeViewModel
import dev.landen.env.home.LocalIconCache
import dev.landen.env.home.SearchScreen
import dev.landen.env.notifications.EnvNotificationListener
import dev.landen.env.settings.CardSettingsScreen
import dev.landen.env.settings.DeveloperScreen
import dev.landen.env.settings.FeedSettingsScreen
import dev.landen.env.settings.SettingsSheet
import dev.landen.env.settings.SetupScreen
import dev.landen.env.settings.SystemChecks
import dev.landen.env.settings.startSafely
import dev.landen.env.todo.TodoScreen
import dev.landen.env.update.UpdateState
import dev.landen.env.update.homeBanner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What Home knows about the phone's setup, re-read on every resume. */
private data class SystemState(
    val isDefaultHome: Boolean = true,
    val notificationAccess: Boolean = true,
    val everGranted: Boolean = false,
    val listenerDownLong: Boolean = false,
)

/**
 * The one activity. It's the HOME activity, so pressing Home always lands here.
 * Back on Home does nothing; back anywhere else goes up one level.
 */
class MainActivity : ComponentActivity() {

    private val container get() = (application as EnvApp).container
    private val viewModel: HomeViewModel by viewModels { HomeViewModel.factory(container) }
    private val feedViewModel: FeedViewModel by viewModels { FeedViewModel.factory(container, applicationContext) }

    private var screen by mutableStateOf(Screen.Home)
    private var settingsOpen by mutableStateOf(false)
    private var system by mutableStateOf(SystemState())

    private val homeRoleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshSystem() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            EnvTheme {
                CompositionLocalProvider(LocalIconCache provides container.icons) {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val update by container.updates.state.collectAsStateWithLifecycle()
                    val settings by container.settings.state.collectAsStateWithLifecycle()

                    BackHandler(enabled = true) {
                        if (screen != Screen.Home) screen = screen.parent
                        // On Home: do nothing, like a normal launcher.
                    }

                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = { transitionFor(initialState, targetState) },
                        label = "screens",
                    ) { current ->
                        val back = { screen = current.parent }
                        when (current) {
                            Screen.Home -> HomeScreen(
                                state = state,
                                banners = banners(update, settings, system),
                                cards = {
                                    HomeCards(
                                        container = container,
                                        onOpenCardSettings = { screen = Screen.CardSettings },
                                        onOpenSetup = { screen = Screen.Setup },
                                    )
                                },
                                onOpenSearch = { screen = Screen.Search },
                                onOpenFeed = { screen = Screen.Feed },
                                onOpenTodo = { screen = Screen.Todo },
                                onOpenSettings = { settingsOpen = true },
                                onLaunch = { key -> launch(key) },
                                onTogglePin = viewModel::togglePin,
                                onAppInfo = container.apps::openAppInfo,
                            )
                            Screen.Search -> SearchScreen(
                                state = state,
                                onQueryChange = viewModel::setQuery,
                                onLaunch = { key ->
                                    launch(key)
                                    screen = Screen.Home
                                },
                                onTogglePin = viewModel::togglePin,
                                onAppInfo = container.apps::openAppInfo,
                            )
                            Screen.Feed -> FeedScreen(
                                viewModel = feedViewModel,
                                onClose = back,
                                onOpenDismissed = { screen = Screen.Dismissed },
                                onOpenAccessSettings = { screen = Screen.Setup },
                            )
                            Screen.Todo -> TodoScreen(onClose = back)
                            Screen.Dismissed -> DismissedScreen(container, onBack = back)
                            Screen.Setup -> SetupScreen(container, onBack = back, onOpenCardSettings = { screen = Screen.CardSettings })
                            Screen.FeedSettings -> FeedSettingsScreen(container, onBack = back)
                            Screen.CardSettings -> CardSettingsScreen(container, onBack = back)
                            Screen.Developer -> DeveloperScreen(
                                container,
                                onBack = back,
                                onOpenRawLog = { screen = Screen.RawLog },
                                onOpenInjector = { screen = Screen.Injector },
                            )
                            Screen.RawLog -> RawLogScreen(container, onBack = back)
                            Screen.Injector -> InjectorScreen(container, onBack = back)
                        }
                    }

                    if (settingsOpen) {
                        SettingsSheet(
                            updateState = update,
                            onCheckForUpdates = { container.updates.check() },
                            onInstallUpdate = { installIfAvailable(update) },
                            onOpen = { target ->
                                settingsOpen = false
                                screen = target
                            },
                            onSwitchHomeApp = { openHomeAppSettings() },
                            onDismiss = { settingsOpen = false },
                        )
                    }
                }
            }
        }

        // Background jobs (hourly weather, daily cleanup), started a few seconds after Home is up.
        lifecycleScope.launch {
            delay(5_000)
            runCatching { Schedules.ensure(applicationContext) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home (or swiping home) while already here returns to Home.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            screen = Screen.Home
            settingsOpen = false
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching { container.music.start() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { container.music.stop() }
    }

    override fun onResume() {
        super.onResume()
        container.updates.checkIfDue() // runs in the background after a delay
        refreshSystem()
        if (screen == Screen.Feed) feedViewModel.refreshAccess()
        container.appScope.launch {
            runCatching { if (container.weather.isConfigured()) container.weather.refresh() }
        }
    }

    private fun refreshSystem() {
        val access = SystemChecks.hasNotificationAccess(this)
        val health = container.health
        if (access && !health.everGranted) health.everGranted = true
        if (!access && health.everGranted) {
            // Access was turned off: the raw log is debug data, so don't keep it around.
            container.appScope.launch { runCatching { container.feedRepository.purgeRawLog() } }
        }
        system = SystemState(
            isDefaultHome = SystemChecks.isDefaultHome(this),
            notificationAccess = access,
            everGranted = health.everGranted,
            listenerDownLong = access && health.disconnectedLong(System.currentTimeMillis()),
        )
    }

    private fun banners(update: UpdateState, settings: EnvSettings, s: SystemState): List<HomeBanner> = buildList {
        if (!s.isDefaultHome) {
            add(HomeBanner("Not your default Home yet, so swiping home goes to One UI Home. Tap to fix.", urgent = false) { requestDefaultHome() })
        }
        when {
            !s.notificationAccess && s.everGranted ->
                add(HomeBanner("Notification access is off, so the Feed stopped updating. Tap to fix.", urgent = true) { screen = Screen.Setup })
            !s.notificationAccess ->
                add(HomeBanner("Turn on notification access so the Feed can fill in. Tap to set up.", urgent = false) { screen = Screen.Setup })
            s.listenerDownLong ->
                add(HomeBanner("The Feed stopped listening. Tap to restart it.", urgent = true) {
                    runCatching { NotificationListenerService.requestRebind(EnvNotificationListener.componentName(this@MainActivity)) }
                    refreshSystem()
                })
        }
        settings.takeoverOffReason?.let { reason ->
            add(HomeBanner("Take over the shade turned itself off ($reason). Tap to review.", urgent = false) {
                container.settings.update { it.copy(takeoverOffReason = null) }
                screen = Screen.FeedSettings
            })
        }
        update.homeBanner()?.let { text -> add(HomeBanner(text, urgent = false) { installIfAvailable(update) }) }
    }

    private fun requestDefaultHome() {
        val req = SystemChecks.requestDefaultHomeIntent(this)
        if (req != null) runCatching { homeRoleLauncher.launch(req) }.onFailure { startSafely(SystemChecks.homeSettingsIntent()) }
        else startSafely(SystemChecks.homeSettingsIntent())
    }

    private fun launch(key: String) {
        container.apps.launch(key)
    }

    private fun installIfAvailable(update: UpdateState) {
        if (update is UpdateState.Available) container.updates.install(update.release)
    }

    /** Escape hatch: Android's "Default Home app" picker. */
    private fun openHomeAppSettings() {
        settingsOpen = false
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

private fun transitionFor(from: Screen, to: Screen): ContentTransform {
    val duration = 220
    val spec = tween<androidx.compose.ui.unit.IntOffset>(duration)
    return when {
        to == Screen.Search -> slideInVertically(spec) { it } + fadeIn() togetherWith fadeOut(tween(duration))
        from == Screen.Search -> fadeIn(tween(duration)) togetherWith slideOutVertically(spec) { it } + fadeOut()
        to == Screen.Feed && from == Screen.Home -> slideInVertically(spec) { -it } + fadeIn() togetherWith fadeOut(tween(duration))
        from == Screen.Feed && to == Screen.Home -> fadeIn(tween(duration)) togetherWith slideOutVertically(spec) { -it } + fadeOut()
        to == Screen.Todo -> slideInHorizontally(spec) { -it } + fadeIn() togetherWith fadeOut(tween(duration))
        from == Screen.Todo -> fadeIn(tween(duration)) togetherWith slideOutHorizontally(spec) { -it } + fadeOut()
        else -> fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
    }
}
