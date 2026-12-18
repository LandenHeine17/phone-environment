package dev.landen.env.core

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

object PendingIntents {
    /**
     * Sends another app's PendingIntent while our UI is on screen. Android 14+ blocks the
     * activity start unless the sender opts in to lending its foreground status.
     */
    fun sendFromForeground(context: Context, pi: PendingIntent, fill: Intent? = null): Boolean = try {
        @Suppress("DEPRECATION")
        val options = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
        pi.send(context, 0, fill, null, null, null, options)
        true
    } catch (e: Exception) {
        false
    }
}
