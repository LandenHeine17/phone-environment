package dev.landen.env.alarms.ring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.text.format.DateFormat
import dev.landen.env.MainActivity
import dev.landen.env.R
import dev.landen.env.alarms.AlarmBook
import dev.landen.env.alarms.AlarmReceiver
import dev.landen.env.alarms.AlarmTimes
import java.time.ZoneId

/** The alarm's notifications: ringing (which opens the full screen), snoozed, and missed. */
object AlarmNotes {
    const val RINGING = 7001
    private const val SNOOZED = 7002
    private const val MISSED = 7003
    /** Every alarm channel starts with this, and the Feed leaves them alone. */
    const val PREFIX = "alarm_"
    private const val LOUD = "${PREFIX}ringing"
    private const val QUIET = "${PREFIX}quiet"

    private fun channels(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(LOUD, "Ringing alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shows the alarm on the whole screen. Alarms need this one on."
            setSound(null, null) // the alarm makes its own sound
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(QUIET, "Snoozed, missed and already on the screen", NotificationManager.IMPORTANCE_LOW).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        return nm
    }

    fun post(context: Context, id: Int, n: Notification) = runCatching { channels(context).notify(id, n) }

    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(context, 7101, RingActivity.intent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun button(context: Context, action: String, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id, Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.parse("alarm:$id")).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun act(context: Context, name: String, intent: PendingIntent) = Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_alarm), name, intent).build()

    /** [under]: the ringing screen is up already, so this only sits in the shade instead of dropping down over it. */
    fun ringing(context: Context, b: AlarmBook, under: Boolean = false): Notification {
        channels(context)
        val ring = b.ringing.firstOrNull()
        val a = ring?.let { b.alarm(it.id) }
        val open = open(context)
        val n = Notification.Builder(context, if (under) QUIET else LOUD)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(a?.label?.ifBlank { null } ?: "Alarm")
            .setContentText(a?.let { AlarmTimes.clock(it.hour, it.minute, DateFormat.is24HourFormat(context)) })
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
        if (!under) n.setFullScreenIntent(open, true)
        if (a != null && ring != null) {
            if (b.canSnooze(ring)) n.addAction(act(context, "Snooze ${a.snooze} min", button(context, AlarmReceiver.SNOOZE, a.id)))
            n.addAction(if (a.challenges.isEmpty()) act(context, "Turn off", button(context, AlarmReceiver.STOP, a.id)) else act(context, "Start the challenge", open))
        }
        return n.build()
    }

    /** Snoozed and missed. */
    fun update(context: Context, b: AlarmBook) {
        val nm = runCatching { channels(context) }.getOrNull() ?: return
        val zone = ZoneId.systemDefault()
        val h24 = DateFormat.is24HourFormat(context)
        val nap = b.naps.minByOrNull { it.until }
        if (nap == null) nm.cancel(SNOOZED)
        else runCatching {
            nm.notify(SNOOZED, Notification.Builder(context, QUIET)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("Rings again at ${AlarmTimes.clock(nap.until, h24, zone)}")
                .setContentText(listOfNotNull(b.alarm(nap.id)?.label?.ifBlank { null }, "Tap to turn it off now").joinToString(" · "))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(PendingIntent.getActivity(context, 7102, RingActivity.intent(context, nap = nap.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .build())
        }
        val missed = b.missed.maxByOrNull { it.at }
        if (missed == null) nm.cancel(MISSED)
        else runCatching {
            val a = b.alarm(missed.id)
            nm.notify(MISSED, Notification.Builder(context, QUIET)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("Missed your ${AlarmTimes.clock(missed.at, h24, zone)} alarm")
                .setContentText(listOfNotNull(a?.label?.ifBlank { null }, if (missed.rang) "It rang and nobody turned it off" else "The phone was off").joinToString(" · "))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(
                    context, 7103,
                    Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
                .build())
        }
    }
}
