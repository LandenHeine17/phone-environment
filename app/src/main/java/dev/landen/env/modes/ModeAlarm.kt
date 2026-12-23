package dev.landen.env.modes

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.landen.env.EnvApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime

/**
 * Wakes the app when a time rule starts or ends, so Wind-down turns the screen gray at 11 PM while
 * you're in another app, not the next time you visit Home. One alarm, only for time rules, and
 * Android may move it by a few minutes to save battery.
 */
object ModeAlarm {
    fun set(context: Context, at: ZonedDateTime?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ModeAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) alarms.cancel(pending)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending)
    }
}

/** Not exported: only the alarm above can send it. */
class ModeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as? EnvApp)?.container ?: return
        val result = goAsync()
        container.appScope.launch {
            try {
                withTimeoutOrNull(8_000) {
                    container.modes.evaluate(inBackground = true)
                    container.applySystemLook()
                }
            } finally {
                result.finish()
            }
        }
    }
}
