package dev.landen.env.alarms

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/** Something on the phone that would make an alarm worse, and the switch that fixes it. */
data class AlarmProblem(
    val text: String,
    val button: String,
    /** Ask for this in a box… */
    val permission: String? = null,
    /** …or open this page of Android's settings. */
    val page: Intent? = null,
)

object AlarmHealth {
    fun check(context: Context, book: AlarmBook): List<AlarmProblem> {
        val pkg = Uri.parse("package:${context.packageName}")
        val nm = context.getSystemService(NotificationManager::class.java)
        fun allowed(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val list = ArrayList<AlarmProblem>()
        fun check(block: () -> AlarmProblem?) { runCatching(block).getOrNull()?.let { list += it } }
        check {
            if (!allowed(Manifest.permission.POST_NOTIFICATIONS)) AlarmProblem("Alarms need notifications: that's how Android puts one on a locked screen.", "Allow notifications", permission = Manifest.permission.POST_NOTIFICATIONS)
            else if (!nm.areNotificationsEnabled()) AlarmProblem("Phone Env's notifications are off, so an alarm can't show on a locked screen.", "Turn them on", page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            else null
        }
        check { if (nm.canUseFullScreenIntent()) null else AlarmProblem("Android doesn't let Phone Env fill the screen when an alarm rings.", "Allow full screen", page = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)) }
        check { if (context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) null else AlarmProblem("Android doesn't let Phone Env ring at an exact time.", "Allow it", page = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)) }
        check { if (context.getSystemService(ActivityManager::class.java).isBackgroundRestricted) AlarmProblem("Phone Env's battery use is set to Restricted, which can hold alarms back. Set it to Unrestricted.", "Open app info", page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) else null }
        check { if (silencesAlarms(nm)) AlarmProblem("Do Not Disturb silences alarms on this phone right now. Phone Env tries to sound anyway, but allow alarms there to be safe.", "Open Do Not Disturb", page = Intent("android.settings.ZEN_MODE_SETTINGS")) else null }
        check {
            if (book.alarms.any { a -> a.on && a.challenges.any { it.kind.needsCamera } } && !allowed(Manifest.permission.CAMERA)) AlarmProblem("Scanning and push-ups need the camera. Without it you'd get math instead.", "Allow the camera", permission = Manifest.permission.CAMERA)
            else null
        }
        return list
    }

    private fun silencesAlarms(nm: NotificationManager): Boolean = when (nm.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_NONE -> true
        // Reading the rules needs access Phone Env has through notification access; without it, no news.
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> nm.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0
        else -> false
    }

    /** What no app can do anything about. Shown in the menu, so it's no surprise. */
    val LIMITS = listOf(
        "A phone that's off or out of battery can't ring. After a restart alarms ring again, even before you unlock it.",
        "Force stop in Android's app info stops every alarm until you open Phone Env again. Uninstalling it does too.",
        "Holding the power button can still turn the phone off while one rings. If you turn it back on within an hour, it carries on.",
        "It plays on the phone's own speaker at the volume you picked, also on silent, on vibrate and with headphones in.",
        "It's silent while you do a challenge. Do nothing for a while (15 seconds of shaking, up to 2 minutes for a code) and the sound comes back until you go on.",
        "On a call it's quiet for the first minute, then full volume.",
        "A challenge can always be swapped for math, and nobody turning it off for 15 minutes gives it a 5 minute rest. After four rounds it gives up and leaves a note.",
        "The camera's picture for scanning and push-ups stays on the phone and is never saved.",
    )
}
