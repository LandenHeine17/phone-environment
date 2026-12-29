package dev.landen.env.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.landen.env.alarms.ring.RingService
import java.util.TimeZone

/** An alarm is due, a snooze is over, or a button on the notification was pressed. Not exported, in the ":alarm" process. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.schemeSpecificPart?.toIntOrNull() ?: 0
        Log.i("EnvAlarms", "${intent.action?.substringAfterLast('.')} $id")
        val store = AlarmStore.get(context)
        val book = when (intent.action) {
            DUE -> store.now { now, zone -> due(id, now, zone) }
            NAP_OVER -> store.now { now, zone -> napOver(id, now, zone) }
            // The buttons are only there when there's nothing to do first.
            SNOOZE -> store.now { now, _ -> snooze(id, now) }
            STOP -> store.now { now, _ -> if (alarm(id)?.challenges.isNullOrEmpty()) done(id, now) else this }
            else -> store.reload()
        }
        RingService.follow(context, book)
    }

    companion object {
        const val DUE = "dev.landen.env.alarms.DUE"
        const val NAP_OVER = "dev.landen.env.alarms.NAP_OVER"
        const val STILL_RINGING = "dev.landen.env.alarms.STILL_RINGING"
        const val SNOOZE = "dev.landen.env.alarms.SNOOZE"
        const val STOP = "dev.landen.env.alarms.STOP"
    }
}

/**
 * The phone restarted (also before you've unlocked it), the app was updated, or the clock or time zone
 * changed: work out every alarm again and ring what's due.
 */
class AlarmSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        Log.i("EnvAlarms", "planning again: ${intent.action?.substringAfterLast('.')}")
        // This process can hear about a new time zone before it's in it, and would plan for the old one.
        intent.getStringExtra(Intent.EXTRA_TIMEZONE)?.let { TimeZone.setDefault(TimeZone.getTimeZone(it)) }
        RingService.follow(context, AlarmStore.get(context).now { now, zone -> plan(now, zone) })
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
