package dev.landen.env.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.EnvApp
import dev.landen.env.MainActivity
import dev.landen.env.backup.BackupScreen
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.debug.InjectorScreen
import dev.landen.env.debug.RawLogScreen
import dev.landen.env.home.LocalIconCache
import dev.landen.env.immich.Place
import dev.landen.env.looks.PictureScreen
import dev.landen.env.looks.canShowWallpaper
import dev.landen.env.looks.WithPicture
import dev.landen.env.looks.picture
import dev.landen.env.looks.rememberScreenPicture
import dev.landen.env.looks.showWallpaper
import dev.landen.env.modes.ModeEditScreen
import dev.landen.env.modes.ModesScreen

/**
 * Phone Env's settings, as an app of their own: they show in Recents, switch like any other app and
 * have their own entry in the app list. The gear on Home, a long-press there and "settings" in
 * search all open this.
 */
class SettingsActivity : ComponentActivity() {
    private val container get() = (application as EnvApp).container

    private var trail by mutableStateOf(SettingsTrail.of(SettingsPage.Main))
    private var forward by mutableStateOf(true)
    /** The mode open in the editor; null is a new one. */
    private var editing by mutableStateOf<Long?>(null)
    /** Which screen the Immich photos are being picked for. */
    private var picking by mutableStateOf(Place.Home)

    private val nav = object : SettingsNav {
        override fun open(page: SettingsPage) {
            forward = true
            trail = trail.open(page)
        }

        override fun back() {
            if (!trail.canGoBack) return finish()
            forward = false
            trail = trail.back()
        }

        override fun pickPhotos(place: Place) {
            picking = place
            open(SettingsPage.ImmichPick)
        }

        override fun room(screen: String) {
            startActivity(
                Intent(this@SettingsActivity, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SCREEN, screen)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.canShowWallpaper()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (savedInstanceState != null) {
            trail = SettingsTrail.decode(savedInstanceState.getString(STATE_TRAIL))
            editing = savedInstanceState.getLong(STATE_MODE, 0).takeIf { it > 0 }
            picking = if (savedInstanceState.getBoolean(STATE_LOCK)) Place.Lock else Place.Home
        } else {
            trail = SettingsTrail.of(pageIn(intent) ?: SettingsPage.Main)
        }
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons, LocalHapticsOn provides settings.haptics) {
                    BackHandler(enabled = trail.canGoBack) { nav.back() }
                    val picture = rememberScreenPicture(container.looks, PictureScreen.Settings)
                    val wallpaper = picture?.isWallpaper == true
                    LaunchedEffect(wallpaper) { window.showWallpaper(wallpaper) }
                    // Keeps each page's scroll position while you're a page further in.
                    val pages = rememberSaveableStateHolder()
                    Box(Modifier.fillMaxSize().then(if (wallpaper) Modifier else Modifier.background(MaterialTheme.colorScheme.surface)).picture(picture)) { WithPicture(picture) { AnimatedContent(
                        targetState = trail,
                        transitionSpec = {
                            val from = if (forward) 1 else -1
                            slideInHorizontally(tween(220)) { from * it / 10 } + fadeIn(tween(220)) togetherWith fadeOut(tween(120))
                        },
                        contentKey = { it.current },
                        label = "settings",
                    ) { at ->
                        pages.SaveableStateProvider(at.current.name) { Show(at.current) }
                    } } }
                }
            }
        }
    }

    @Composable
    private fun Show(page: SettingsPage) {
        val c = container
        val back = nav::back
        when (page) {
            SettingsPage.Main -> MainPage(c, nav)
            SettingsPage.Setup -> SetupPage(c, nav)
            SettingsPage.Home -> HomePage(c, nav)
            SettingsPage.Background -> WallpaperPage(c, nav)
            SettingsPage.OtherScreens -> OtherScreensPage(c, nav)
            SettingsPage.Immich -> ImmichPage(c, nav)
            SettingsPage.ImmichPick -> ImmichPickPage(c, picking, onPlace = { picking = it }, onBack = back)
            SettingsPage.Modes -> ModesScreen(c, onBack = back, onEdit = { id -> editing = id; nav.open(SettingsPage.ModeEdit) })
            SettingsPage.ModeEdit -> ModeEditScreen(c, editing, onBack = back)
            SettingsPage.Weather -> WeatherPage(c, back)
            SettingsPage.Rooms -> RoomsScreen(c, onBack = back)
            SettingsPage.PhoneLook -> PhoneLookPage(c, back)
            SettingsPage.Feed -> FeedPage(c, nav)
            SettingsPage.PullDown -> PullDownPage(c, back)
            SettingsPage.QuietApps -> QuietAppsPage(c, back)
            SettingsPage.HidePanel -> HidePanelPage(c, back)
            SettingsPage.Learned -> LearnedScreen(c, onBack = back)
            SettingsPage.Calendar -> CalendarPage(c, nav)
            SettingsPage.Plans -> PlansPage(c, nav)
            SettingsPage.PlanRules -> PlanRulesPage(c, back)
            SettingsPage.Tasks -> TasksPage(c, back)
            SettingsPage.Voice -> VoicePage(c, nav)
            SettingsPage.VoiceLaunch -> VoiceLaunchPage(c, nav)
            SettingsPage.ShakeCommands -> ShakeCommandsPage(c, nav)
            SettingsPage.Accounts -> AccountsPage(c, nav)
            SettingsPage.Gmail -> GmailPage(c, back)
            SettingsPage.GitHub -> GitHubPage(c, back)
            SettingsPage.AiModel -> AiModelPage(c, back)
            SettingsPage.PrivateSpace -> PrivateSpacePage(c, back)
            SettingsPage.About -> AboutPage(c, nav)
            SettingsPage.Backup -> BackupScreen(c, onBack = back)
            SettingsPage.Developer -> DeveloperScreen(
                c,
                onBack = back,
                onOpenRawLog = { nav.open(SettingsPage.RawLog) },
                onOpenInjector = { nav.open(SettingsPage.Injector) },
            )
            SettingsPage.RawLog -> RawLogScreen(c, onBack = back)
            SettingsPage.Status -> StatusPage(c, back)
            SettingsPage.Injector -> InjectorScreen(c, onBack = back)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // From the app list it comes back where you left it; a banner or the gear asks for a page.
        pageIn(intent)?.let {
            forward = true
            trail = SettingsTrail.of(it)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TRAIL, trail.encode())
        outState.putBoolean(STATE_LOCK, picking == Place.Lock)
        editing?.let { outState.putLong(STATE_MODE, it) }
    }

    override fun onResume() {
        super.onResume()
        // You may have just changed something in Android's settings, or run the laptop command.
        container.systemLook.refresh()
        container.apps.refresh()
        container.edgeHandle.sync()
        container.twist.sync()
    }

    private fun pageIn(intent: Intent?): SettingsPage? =
        intent?.getStringExtra(EXTRA_PAGE)?.let { name -> SettingsPage.entries.firstOrNull { it.name == name && it != SettingsPage.ModeEdit } }

    companion object {
        private const val EXTRA_PAGE = "dev.landen.env.SETTINGS_PAGE"
        private const val STATE_TRAIL = "trail"
        private const val STATE_MODE = "mode"
        private const val STATE_LOCK = "picking_lock"

        fun open(context: Context, page: SettingsPage = SettingsPage.Main) {
            runCatching {
                context.startActivity(
                    Intent(context, SettingsActivity::class.java)
                        .putExtra(EXTRA_PAGE, page.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
