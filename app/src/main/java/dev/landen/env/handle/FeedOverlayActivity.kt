package dev.landen.env.handle

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.EnvApp
import dev.landen.env.MainActivity
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.feed.FeedScreen
import dev.landen.env.feed.FeedViewModel
import dev.landen.env.home.LocalIconCache
import dev.landen.env.looks.PictureScreen
import dev.landen.env.looks.WithPicture
import dev.landen.env.looks.picture
import dev.landen.env.looks.rememberScreenPicture
import dev.landen.env.settings.SettingsActivity
import dev.landen.env.settings.SettingsPage
import dev.landen.env.status.Used

/**
 * The Feed on top of whatever app you're in, pulled down by the strip under the status bar (or
 * opened by the Feed tile). Tap outside it or press Back to close. Opening something from here goes through the same path as Home, so
 * Lock Party still sees it, and then this closes.
 */
class FeedOverlayActivity : ComponentActivity() {
    private val container get() = (application as EnvApp).container
    private val feedViewModel: FeedViewModel by viewModels { FeedViewModel.factory(container, applicationContext) }

    /** The strip is still being dragged, so the Feed follows it down. */
    private var following by mutableStateOf(false)
    private var opening by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        following = savedInstanceState == null && intent.getBooleanExtra(EXTRA_FOLLOW, false)
        if (savedInstanceState == null) container.uses.add(Used.PulledDown)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            val gmail by container.gmail.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { container.gmail.refresh() }
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons, LocalHapticsOn provides settings.haptics) {
                    key(opening) {
                        PullPane(container.edgeHandle.pull.state, following = following, onClosed = { finish() }) {
                            val picture = rememberScreenPicture(container.looks, PictureScreen.PulledFeed)
                            Box(Modifier.fillMaxSize().picture(picture)) { WithPicture(picture) { FeedScreen(
                                viewModel = feedViewModel,
                                onClose = { finish() },
                                onOpenDismissed = { openMain(MainActivity.SCREEN_DISMISSED) },
                                onOpenLearned = { openMain(MainActivity.SCREEN_LEARNED) },
                                onOpenAccessSettings = { openSettings(SettingsPage.Setup) },
                                gmail = gmail,
                                onFixGmail = { openSettings(SettingsPage.Gmail) },
                                onAfterOpen = { finish() },
                            ) } }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        following = intent.getBooleanExtra(EXTRA_FOLLOW, false)
        container.uses.add(Used.PulledDown)
        opening++
    }

    override fun onStart() {
        super.onStart()
        container.edgeHandle.screenVisible("overlay", true)
        runCatching { container.music.start("overlay") }
        feedViewModel.refreshAccess()
    }

    override fun onStop() {
        super.onStop()
        container.edgeHandle.screenVisible("overlay", false)
        runCatching { container.music.stop("overlay") }
        // One-shot: leaving it (Home, another app) closes it.
        if (!isChangingConfigurations) finish()
    }

    private fun openSettings(page: SettingsPage) {
        SettingsActivity.open(this, page)
        finish()
    }

    private fun openMain(screen: String) {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SCREEN, screen)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }

    companion object {
        const val EXTRA_FOLLOW = "follow"
    }
}
