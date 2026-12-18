package dev.landen.env.modes

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.util.Log
import dev.landen.env.cards.CalendarSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime
import kotlin.coroutines.resume

/**
 * Reads what mode rules need, through public APIs only. Each read is skipped unless an enabled
 * rule needs it, has its own permission check and timeout, and returns "unknown" on any failure.
 * Nothing here is stored or sent anywhere.
 */
class ModeSensors(
    private val context: Context,
    private val calendar: CalendarSource,
    /** The calendars picked in Home cards settings (empty = all), so someone else's shared calendar can be left out. */
    private val calendarIds: () -> Set<Long> = { emptySet() },
) {

    data class Needs(val calendar: Boolean, val wifi: Boolean, val location: Boolean, val bluetooth: Boolean) {
        companion object {
            fun of(rules: List<Rule>): Needs {
                val types = rules.filter { it.enabled }.map { it.type }.toSet()
                return Needs(RuleType.Calendar in types, RuleType.Wifi in types, RuleType.Location in types, RuleType.Bluetooth in types)
            }
        }
    }

    suspend fun read(needs: Needs, now: ZonedDateTime = ZonedDateTime.now()): ModeContext {
        val events = if (needs.calendar) runCatching { currentEvents(now.toInstant().toEpochMilli()) }.getOrDefault(emptyList()) else emptyList()
        val wifi = if (needs.wifi) runCatching { wifiName() }.getOrNull() else null
        val loc = if (needs.location) runCatching { lastLocation() }.getOrNull() else null
        val bt = if (needs.bluetooth) runCatching { bluetoothNames() }.getOrDefault(emptySet()) else emptySet()
        return ModeContext(now, events, wifi, loc?.first, loc?.second, bt)
    }

    fun has(permission: String): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    val hasFineLocation: Boolean get() = has(Manifest.permission.ACCESS_FINE_LOCATION)
    val hasBluetooth: Boolean get() = has(Manifest.permission.BLUETOOTH_CONNECT)
    val hasCalendar: Boolean get() = calendar.hasPermission()

    val locationOn: Boolean
        get() = runCatching { context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true }.getOrDefault(false)

    /** Timed events happening now (all-day events don't count, so a due date doesn't flip modes). */
    fun currentEvents(now: Long): List<Pair<String, Long>> =
        calendar.upcoming(calendarIds(), now)
            .filter { !it.allDay && it.begin <= now && now < it.end }
            .map { it.title to it.calendarId }

    /** Current Wi-Fi name, or null. Needs precise location and Location turned on (Android's rule). */
    @SuppressLint("MissingPermission")
    suspend fun wifiName(): String? {
        if (!hasFineLocation) return null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val fromCallback = withTimeoutOrNull(1_500) {
            suspendCancellableCoroutine<String?> { cont ->
                val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val ssid = (caps.transportInfo as? WifiInfo)?.ssid
                        if (cont.isActive) cont.resume(clean(ssid))
                    }
                }
                val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
                runCatching { cm.registerNetworkCallback(request, callback) }.onFailure { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { runCatching { cm.unregisterNetworkCallback(callback) } }
            }
        }
        if (fromCallback != null) return fromCallback
        @Suppress("DEPRECATION")
        return runCatching { clean(context.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid) }.getOrNull()
    }

    private fun clean(ssid: String?): String? {
        val s = ssid?.trim()?.removeSurrounding("\"") ?: return null
        return s.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID.removeSurrounding("\"") && it != "<unknown ssid>" }
    }

    /** Last known position (no live GPS). Lat/lon only, kept in memory. */
    @SuppressLint("MissingPermission")
    fun lastLocation(): Pair<Double, Double>? {
        if (!hasFineLocation && !has(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        val best = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 30 * 60_000L }
            .maxByOrNull { it.time } ?: return null
        return best.latitude to best.longitude
    }

    /** Names of connected Bluetooth audio devices (headphones, car, speaker). */
    @SuppressLint("MissingPermission")
    suspend fun bluetoothNames(): Set<String> {
        if (!hasBluetooth) return emptySet()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptySet()
        if (!adapter.isEnabled) return emptySet()
        val out = HashSet<String>()
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            val names = withTimeoutOrNull(1_500) {
                suspendCancellableCoroutine<List<String>> { cont ->
                    val ok = runCatching {
                        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                            override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                                val list = runCatching { proxy.connectedDevices.mapNotNull { it.name } }.getOrDefault(emptyList())
                                runCatching { adapter.closeProfileProxy(p, proxy) }
                                if (cont.isActive) cont.resume(list)
                            }
                            override fun onServiceDisconnected(p: Int) {
                                if (cont.isActive) cont.resume(emptyList())
                            }
                        }, profile)
                    }.getOrDefault(false)
                    if (!ok && cont.isActive) cont.resume(emptyList())
                }
            }
            names?.let { out.addAll(it) }
        }
        return out
    }

    companion object {
        private const val TAG = "EnvModes"
        fun log(msg: String) = Log.i(TAG, msg)
    }
}
