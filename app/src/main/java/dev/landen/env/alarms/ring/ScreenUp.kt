package dev.landen.env.alarms.ring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper

/**
 * Tells Home's process that the alarm screen is up, so its strip leaves the screen and shaking the phone
 * for a challenge doesn't open the shake commands. It wears off by itself in case the end is never said.
 */
object ScreenUp {
    private const val ACTION = "dev.landen.env.alarms.SCREEN"
    private const val UP = "up"
    private const val WEARS_OFF = 20 * 60_000L

    internal fun tell(context: Context, up: Boolean) {
        runCatching { context.sendBroadcast(Intent(ACTION).setPackage(context.packageName).putExtra(UP, up).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)) }
    }

    fun follow(context: Context, onChange: (Boolean) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val over = Runnable { onChange(false) }
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    val up = i?.getBooleanExtra(UP, false) == true
                    main.removeCallbacks(over)
                    if (up) main.postDelayed(over, WEARS_OFF)
                    onChange(up)
                }
            }, IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED)
        }
    }
}
