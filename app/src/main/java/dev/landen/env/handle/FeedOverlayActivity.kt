package dev.landen.env.handle

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.EnvApp
import dev.landen.env.MainActivity
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.feed.FeedScreen
import dev.landen.env.feed.FeedViewModel
import dev.landen.env.gmail.GmailClient
import dev.landen.env.home.LocalIconCache

/**
 * The Feed on top of whatever app you're in, opened by pulling the edge handle. Tap outside it
 * or press Back to close. Opening something from here goes through the same path as Home, so
 * Lock Party still sees it, and then this closes.
 */
class FeedOverlayActivity : ComponentActivity() {
    private val container get() = (application as EnvApp).container
    private val feedViewModel: FeedViewModel by viewModels { FeedViewModel.factory(container, applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            val gmail by container.gmail.state.collectAsStateWithLifecycle()
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                shown = true
                container.gmail.refresh()
            }
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons, LocalHapticsOn provides settings.haptics) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        AnimatedVisibility(
                            visible = shown,
                            enter = slideInVertically(tween(260)) { -it } + fadeIn(tween(200)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.88f)
                                    .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                            ) {
                                FeedScreen(
                                    viewModel = feedViewModel,
                                    onClose = { finish() },
                                    onOpenDismissed = { openMain(MainActivity.SCREEN_DISMISSED) },
                                    onOpenAccessSettings = { openMain(MainActivity.SCREEN_SETUP) },
                                    gmail = gmail,
                                    onOpenGmail = { container.launchPackage(GmailClient.GMAIL_PACKAGE) },
                                    onFixGmail = { openMain(MainActivity.SCREEN_SETUP) },
                                    onAfterOpen = { finish() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.edgeHandle.screenVisible("overlay", true)
        feedViewModel.refreshAccess()
    }

    override fun onStop() {
        super.onStop()
        container.edgeHandle.screenVisible("overlay", false)
        // One-shot: leaving it (Home, another app) closes it.
        if (!isChangingConfigurations) finish()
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
}
