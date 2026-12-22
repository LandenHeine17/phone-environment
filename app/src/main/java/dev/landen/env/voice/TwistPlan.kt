package dev.landen.env.voice

/**
 * What the twist watcher should be doing right now. Pure so it can be tested.
 *
 * [keepAlive]: run the small foreground service. Android stops sending motion readings to apps it
 * considers in the background (and Samsung freezes them), which is why build 49's twist worked
 * once, while Phone Env was on screen, and then went quiet. The service keeps Phone Env counted as
 * running, so readings keep coming. It stays up while the feature is on, screen on or off, because
 * Android may not let it start again later from the background.
 *
 * [readSensor]: read the gyroscope. Only with the screen on, and not while the voice screen is up.
 */
data class TwistPlan(val keepAlive: Boolean, val readSensor: Boolean) {
    companion object {
        fun decide(settingOn: Boolean, safeMode: Boolean, hasGyro: Boolean, screenOn: Boolean, voiceShowing: Boolean): TwistPlan {
            val enabled = settingOn && !safeMode && hasGyro
            return TwistPlan(keepAlive = enabled, readSensor = enabled && screenOn && !voiceShowing)
        }
    }
}
