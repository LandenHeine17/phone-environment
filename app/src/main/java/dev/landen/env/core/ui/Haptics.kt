package dev.landen.env.core.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/** Settings → Look and feel → Haptics. On by default. */
val LocalHapticsOn = staticCompositionLocalOf { true }

/** Small taps of vibration for gestures and confirmations. Follows the phone's own touch-feedback setting too. */
class Haptics(private val view: View, private val on: Boolean) {
    /** A light tick: a swipe that opens something, a toggle. */
    fun tick() = perform(HapticFeedbackConstants.CLOCK_TICK)
    /** Something worked: saved, sent, mode switched. */
    fun confirm() = perform(HapticFeedbackConstants.CONFIRM)
    /** Something didn't work. */
    fun reject() = perform(HapticFeedbackConstants.REJECT)
    fun longPress() = perform(HapticFeedbackConstants.LONG_PRESS)

    private fun perform(constant: Int) {
        if (on) runCatching { view.performHapticFeedback(constant) }
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    val on = LocalHapticsOn.current
    return remember(view, on) { Haptics(view, on) }
}
