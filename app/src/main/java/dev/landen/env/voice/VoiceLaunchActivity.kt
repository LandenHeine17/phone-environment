package dev.landen.env.voice

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.landen.env.EnvApp
import dev.landen.env.MainActivity
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.home.AppEntry
import dev.landen.env.home.AppIcon
import dev.landen.env.home.LocalIconCache
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Say an app's name and it opens. Opened by two wrist twists (screen on), by Samsung's side key
 * (double press → open "Voice launch"), or from search. Shows over the lock screen; if the phone
 * is locked, the app opens only after you unlock with your fingerprint or PIN.
 *
 * Only opens when it's sure. Otherwise "Didn't catch that" and it listens again (3 tries).
 * Apps open the normal way, so Lock Party still sees and blocks them.
 */
class VoiceLaunchActivity : ComponentActivity() {

    private val container get() = (application as EnvApp).container

    sealed interface Ui {
        data class Listening(val partial: String? = null, val note: String? = null, val hint: String? = null) : Ui
        data class Opening(val app: AppEntry) : Ui
        data class Unlock(val app: AppEntry) : Ui
        data class GaveUp(val heard: String?, val hint: String?) : Ui
        data class Problem(val message: String) : Ui
        data object NeedMic : Ui
    }

    private var ui by mutableStateOf<Ui>(Ui.Listening())
    private var level by mutableFloatStateOf(0f)
    private var tries = 0
    private var awaitingUnlock = false
    private var restartJob: Job? = null
    private lateinit var input: VoiceInput

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listen() else ui = Ui.NeedMic
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Starts loading the app list now if the process just woke up.
        container.apps
        input = VoiceInput(this, object : VoiceInput.Events {
            override fun onListening() {
                val u = ui
                if (u !is Ui.Listening) ui = Ui.Listening()
            }
            override fun onLevel(level: Float) { this@VoiceLaunchActivity.level = level }
            override fun onPartial(text: String) {
                val u = ui
                ui = if (u is Ui.Listening) u.copy(partial = text, note = null, hint = null) else Ui.Listening(partial = text)
            }
            override fun onHeard(guesses: List<String>) = decide(guesses)
            override fun onNothing() = missed(null, null)
            override fun onProblem(message: String) { level = 0f; ui = Ui.Problem(message) }
        })

        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        AnimatedVisibility(visible = shown, enter = slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180))) {
                            Panel()
                        }
                    }
                }
            }
        }
        start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Twisted again or side key again while it's still around: always start over, even if an
        // unlock it was waiting on never answered (that used to leave it stuck).
        awaitingUnlock = false
        tries = 0
        input.cancel()
        start()
    }

    override fun onStart() {
        super.onStart()
        container.twist.voiceShowing = true
        // Came back after an unlock that never called back: don't stay stuck on "Unlock to open".
        if (awaitingUnlock && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) {
            awaitingUnlock = false
            (ui as? Ui.Unlock)?.let { launchNow(it.app) }
        }
    }

    override fun onStop() {
        super.onStop()
        container.twist.voiceShowing = false
        if (!awaitingUnlock && !isChangingConfigurations) {
            input.cancel()
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        restartJob?.cancel()
        input.cancel()
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun start() {
        if (hasMic()) listen() else ui = Ui.NeedMic
    }

    private fun listen(note: String? = null, hint: String? = null) {
        restartJob?.cancel()
        ui = Ui.Listening(note = note, hint = hint)
        lifecycleScope.launch {
            // App names help the recognizer; wait briefly for the list if the app just started.
            input.hints = installed().map { it.label }.distinct()
            input.start()
        }
    }

    private suspend fun installed(): List<AppEntry> {
        val own = packageName
        val now = container.apps.apps.value
        val list = if (now.isNotEmpty()) now else withTimeoutOrNull(2_000) {
            var l = container.apps.apps.value
            while (l.isEmpty()) { delay(50); l = container.apps.apps.value }
            l
        }.orEmpty()
        return list.filter { it.packageName != own }
    }

    private fun decide(guesses: List<String>) {
        level = 0f
        lifecycleScope.launch {
            when (val r = AppMatcher.match(guesses, installed())) {
                is AppMatcher.Result.Open -> open(r.app)
                is AppMatcher.Result.NotSure -> missed(r.heard, r.hint)
            }
        }
    }

    private fun missed(heard: String?, hint: String?) {
        level = 0f
        tries++
        if (tries >= MAX_TRIES) {
            ui = Ui.GaveUp(heard, hint)
            return
        }
        ui = Ui.Listening(note = "Didn't catch that", hint = hint ?: heard?.let { "Heard \"$it\"" })
        restartJob?.cancel()
        restartJob = lifecycleScope.launch {
            delay(450) // let the recognizer let go of the mic
            listen(note = "Didn't catch that. Say it again.", hint = hint ?: heard?.let { "Heard \"$it\"" })
        }
    }

    private fun open(app: AppEntry) {
        input.cancel()
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            ui = Ui.Unlock(app)
            awaitingUnlock = true
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    awaitingUnlock = false
                    launchNow(app)
                }
                override fun onDismissCancelled() {
                    awaitingUnlock = false
                    finish()
                }
                override fun onDismissError() {
                    awaitingUnlock = false
                    finish()
                }
            })
        } else {
            launchNow(app)
        }
    }

    private fun launchNow(app: AppEntry) {
        ui = Ui.Opening(app)
        // Through LauncherApps like Home, so Lock Party sees it.
        if (container.apps.launch(app.key)) {
            finish()
            noAnimation()
        } else {
            ui = Ui.Problem("Couldn't open ${app.label}.")
        }
    }

    private fun close() {
        input.cancel()
        finish()
    }

    @Suppress("DEPRECATION")
    private fun noAnimation() {
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else overridePendingTransition(0, 0)
    }

    private fun allowMic() {
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            awaitingUnlock = true
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    awaitingUnlock = false
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
                override fun onDismissCancelled() { awaitingUnlock = false }
                override fun onDismissError() { awaitingUnlock = false }
            })
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun openSetup() {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_SETUP)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }

    @Composable
    private fun Panel() {
        val u = ui
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .navigationBarsPadding()
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (u) {
                is Ui.Opening -> AppIcon(u.app.key, 64.dp)
                is Ui.Unlock -> AppIcon(u.app.key, 64.dp)
                else -> MicDot(active = u is Ui.Listening, level = level)
            }
            Spacer(Modifier.height(16.dp))
            val (title, body) = when (u) {
                is Ui.Listening -> (u.note ?: "Say an app") to (u.partial?.let { "\"$it\"" } ?: u.hint)
                is Ui.Opening -> "Opening ${u.app.label}" to null
                is Ui.Unlock -> "Unlock to open ${u.app.label}" to "Use your fingerprint or PIN."
                is Ui.GaveUp -> "Didn't catch that" to (u.hint ?: u.heard?.let { "Heard \"$it\"" })
                is Ui.Problem -> u.message to null
                Ui.NeedMic -> "Phone Env needs the microphone" to "So it can hear which app to open. Nothing you say leaves the phone when on-device speech is set up."
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            if (body != null) {
                Spacer(Modifier.height(6.dp))
                Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            val buttons: List<Pair<String, () -> Unit>> = when (u) {
                is Ui.GaveUp -> listOf("Try again" to { tries = 0; listen() }, "Close" to { close() })
                is Ui.Problem -> listOf("Try again" to { tries = 0; listen() }, "Close" to { close() })
                Ui.NeedMic -> listOf("Allow microphone" to { allowMic() }, "Setup" to { openSetup() })
                else -> emptyList()
            }
            if (buttons.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    buttons.forEachIndexed { i, (label, action) ->
                        if (i == 0) Button(onClick = action) { Text(label) } else OutlinedButton(onClick = action) { Text(label) }
                    }
                }
            }
        }
    }

    @Composable
    private fun MicDot(active: Boolean, level: Float) {
        val grow by animateFloatAsState(if (active) 1f + level * 0.35f else 1f, tween(120), label = "mic")
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(72.dp)
                    .scale(grow)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (active) 0.25f else 0.12f)),
            )
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(EnvIcons.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
            }
        }
    }

    companion object {
        const val MAX_TRIES = 3
        private const val EXTRA_FROM = "from"

        fun open(context: Context, from: String) {
            runCatching {
                context.startActivity(
                    Intent(context, VoiceLaunchActivity::class.java)
                        .putExtra(EXTRA_FROM, from)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
        }
    }
}
