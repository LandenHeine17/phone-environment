package dev.landen.env.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import dev.landen.env.core.AppContainer

/** What Phone Env needs from you once. Settings shows "Finish setup" only while one of these is missing. */
enum class SetupStep { HomeApp, Notifications, Battery, Calendar, Weather, Microphone, LaptopCommand }

/** What's set up right now. */
data class SetupFacts(
    val homeApp: Boolean,
    val notifications: Boolean,
    val battery: Boolean,
    val calendar: Boolean,
    val weather: Boolean,
    val microphone: Boolean,
    /** The wrist twist or the double chop is on, so the microphone matters. */
    val usesVoice: Boolean,
    val laptopCommand: Boolean,
    /** The phone should stay dark, a mode wants a gray screen or a quiet status bar, or fast animations are on. */
    val usesPhoneLook: Boolean,
) {
    /** The steps that apply to how you use the app, in order. */
    val steps: List<SetupStep> get() = SetupStep.entries.filter {
        when (it) {
            SetupStep.Microphone -> usesVoice
            SetupStep.LaptopCommand -> usesPhoneLook
            else -> true
        }
    }

    fun done(step: SetupStep): Boolean = when (step) {
        SetupStep.HomeApp -> homeApp
        SetupStep.Notifications -> notifications
        SetupStep.Battery -> battery
        SetupStep.Calendar -> calendar
        SetupStep.Weather -> weather
        SetupStep.Microphone -> microphone
        SetupStep.LaptopCommand -> laptopCommand
    }

    val missing: List<SetupStep> get() = steps.filterNot(::done)

    companion object {
        fun read(context: Context, c: AppContainer): SetupFacts {
            val s = c.settings.current
            return SetupFacts(
                homeApp = SystemChecks.isDefaultHome(context),
                notifications = SystemChecks.hasNotificationAccess(context),
                battery = SystemChecks.isIgnoringBatteryOptimizations(context),
                calendar = c.calendar.hasPermission(),
                weather = c.weather.isConfigured(),
                microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                usesVoice = s.voiceTwist || s.voiceShake,
                laptopCommand = c.systemLook.allowed.value,
                usesPhoneLook = c.keepDark.on.value || c.systemLook.fastAnimations.value || c.looks.looks.value.values.any { it.grayscale || it.quietStatusBar },
            )
        }
    }
}
