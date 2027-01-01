package dev.landen.env.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import dev.landen.env.MainActivity

/**
 * Asks Android to wake us. [AlarmManager.setAlarmClock] is what alarm clocks use: Android never moves these,
 * leaves its deep sleep for them, and shows the little clock in the status bar.
 */
object AlarmScheduler {
    private const val TAG = "EnvAlarms"
    /** The longest it can be gone. */
    private const val KEEP_MS = 15_000L

    fun sync(context: Context, old: AlarmBook, new: AlarmBook) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val ids = (old.alarms.map { it.id } + new.alarms.map { it.id }).toSet()
        for (id in ids) {
            put(context, alarms, AlarmReceiver.DUE, id, new.armed[id]?.at)
            put(context, alarms, AlarmReceiver.NAP_OVER, id, new.nap(id)?.until)
        }
        if (new.ringing.isEmpty()) keepRinging(context, false)
    }

    private fun put(context: Context, alarms: AlarmManager, action: String, id: Int, at: Long?) {
        val pending = pending(context, action, id)
        if (at == null) {
            alarms.cancel(pending)
            return
        }
        val show = PendingIntent.getActivity(
            context, 7100,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending) }.onFailure { e ->
            // Only if Android took the exact alarm permission away, which it doesn't for this one. Something is better than nothing.
            Log.w(TAG, "exact alarm refused: ${e.javaClass.simpleName}")
            runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
        }
    }

    /**
     * While one rings: come back in a moment and make sure it still does. If Android ends the process that
     * plays the sound, this starts it again. Android also does that by itself, within seconds the first time,
     * but it waits longer each time it has to.
     */
    fun keepRinging(context: Context, on: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pending(context, AlarmReceiver.STILL_RINGING, 0)
        if (!on) return alarms.cancel(pending)
        runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + KEEP_MS, pending) }
    }

    private fun pending(context: Context, action: String, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id,
        Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.parse("alarm:$id")).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
