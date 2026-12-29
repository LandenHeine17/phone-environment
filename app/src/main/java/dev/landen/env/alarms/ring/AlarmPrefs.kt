package dev.landen.env.alarms.ring

import android.content.Context
import android.content.SharedPreferences

/** Small things the ":alarm" process remembers. Only that process uses this file. */
internal object AlarmPrefs {
    fun of(context: Context): SharedPreferences =
        (if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext()).getSharedPreferences("env_alarm_ring", Context.MODE_PRIVATE)
}
