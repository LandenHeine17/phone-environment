package dev.landen.env.voice

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import dev.landen.env.EnvApp
import dev.landen.env.R

/**
 * Keeps Phone Env counted as running so the gyroscope keeps reporting twists over other apps and
 * on the lock screen. Does no work itself: the [TwistWatcher] reads the sensor (screen on only).
 * Shows one quiet notification at the bottom of the panel ("Twist twice to open an app"); tapping
 * it opens voice launch. You can hide it (long-press it → turn off) and twists keep working.
 */
class TwistService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            startForeground(NOTE_ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            true
        }.getOrElse {
            Log.w(TAG, "startForeground failed", it)
            false
        }
        if (!ok) {
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching { (application as EnvApp).container.twist.serviceRunning(true) }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { (application as EnvApp).container.twist.serviceRunning(false) }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EnvTwistService"
        private const val CHANNEL = "voice_launch"
        private const val NOTE_ID = 4801

        /** False if Android didn't allow starting it right now (from the background). */
        fun start(context: Context): Boolean = runCatching {
            context.startForegroundService(Intent(context, TwistService::class.java))
            true
        }.getOrElse { e ->
            if (e is ForegroundServiceStartNotAllowedException) Log.i(TAG, "not allowed from background now")
            else Log.w(TAG, "start failed", e)
            false
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, TwistService::class.java)) }
        }

        private fun notification(context: Context): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            runCatching {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Voice launch (twist)", NotificationManager.IMPORTANCE_MIN).apply {
                        description = "Keeps twist-to-launch working over other apps. Safe to hide."
                        setShowBadge(false)
                    },
                )
            }
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, VoiceLaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Voice launch")
                .setContentText("Twist twice to open an app by voice")
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }
}
