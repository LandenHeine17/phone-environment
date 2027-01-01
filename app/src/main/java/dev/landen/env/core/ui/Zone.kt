package dev.landen.env.core.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.time.ZoneId
import java.util.TimeZone

/**
 * The phone's time zone, also after you travel: Home stays open for weeks, so a zone that's only read
 * once keeps showing the old city's times. Key anything that remembers a zone (a DateFormat does) on this.
 */
@Composable
fun rememberZone(): ZoneId {
    val context = LocalContext.current
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    DisposableEffect(context) {
        val changed = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                // The broadcast can be here before Java's own default has changed, and a DateFormat goes by that.
                intent.getStringExtra(Intent.EXTRA_TIMEZONE)?.let { TimeZone.setDefault(TimeZone.getTimeZone(it)) }
                zone = ZoneId.systemDefault()
            }
        }
        context.registerReceiver(changed, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED))
        zone = ZoneId.systemDefault()
        onDispose { runCatching { context.unregisterReceiver(changed) } }
    }
    return zone
}
