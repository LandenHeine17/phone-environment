package dev.landen.env

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.feed.FeedScreen
import dev.landen.env.home.HomeScreen
import dev.landen.env.home.HomeViewModel
import dev.landen.env.home.LocalIconCache
import dev.landen.env.home.SearchScreen
import dev.landen.env.settings.SettingsSheet
import dev.landen.env.todo.TodoScreen
import dev.landen.env.update.UpdateState
import dev.landen.env.update.homeBanner

/**
 * The one activity. It's the HOME activity, so pressing Home always lands here.
 * Back on Home does nothing; back anywhere else returns to Home.
 */
class MainActivity : ComponentActivity() {

    private val container get() = (application as EnvApp).container
    private val viewModel: HomeViewModel by viewModels { HomeViewModel.factory(container) }

    private var screen by mutableStateOf(Screen.Home)
    private var settingsOpen by mutableStateOf(false)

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

                    BackHandler(enabled = true) {
                        if (screen != Screen.Home) screen = Screen.Home
                        // On Home: do nothing, like a normal launcher.
                    }

                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = { transitionFor(initialState, targetState) },
                        label = "screens",
                    ) { current ->
                        when (current) {
                            Screen.Home -> HomeScreen(
                                state = state,
                                updateBanner = update.homeBanner(),
                                onOpenSearch = { screen = Screen.Search },
                                onOpenFeed = { screen = Screen.Feed },
                                onOpenTodo = { screen = Screen.Todo },
                                onOpenSettings = { settingsOpen = true },
                                onUpdateBannerClick = { installIfAvailable(update) },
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
                            Screen.Feed -> FeedScreen(onClose = { screen = Screen.Home })
                            Screen.Todo -> TodoScreen(onClose = { screen = Screen.Home })
                        }
                    }

                    if (settingsOpen) {
                        SettingsSheet(
                            updateState = update,
                            onCheckForUpdates = { container.updates.check() },
                            onInstallUpdate = { installIfAvailable(update) },
                            onSwitchHomeApp = { openHomeAppSettings() },
                            onDismiss = { settingsOpen = false },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already here closes Search/Feed/To-do and returns to Home.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            screen = Screen.Home
            settingsOpen = false
        }
    }

    override fun onResume() {
        super.onResume()
        container.updates.checkIfDue() // runs in the background after a delay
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
        to == Screen.Feed -> slideInVertically(spec) { -it } + fadeIn() togetherWith fadeOut(tween(duration))
        from == Screen.Feed -> fadeIn(tween(duration)) togetherWith slideOutVertically(spec) { -it } + fadeOut()
        to == Screen.Todo -> slideInHorizontally(spec) { -it } + fadeIn() togetherWith fadeOut(tween(duration))
        from == Screen.Todo -> fadeIn(tween(duration)) togetherWith slideOutHorizontally(spec) { -it } + fadeOut()
        else -> fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
    }
}
