package dev.landen.env.cards

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.core.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Weather from Open-Meteo (free, no key). The only network call that carries anything about
 * you is a rough location (2 decimals). Cached, so Home never waits on the network.
 */
class WeatherRepository(
    private val context: Context,
    private val settings: SettingsStore,
) {
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private val _weather = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = _weather.asStateFlow()

    @Volatile private var loaded = false

    private val client by lazy {
        HttpClient(Android) {
            engine {
                connectTimeout = 10_000
                socketTimeout = 10_000
            }
        }
    }

    /** Reads the cache from disk (call off the main thread). */
    fun loadCache() {
        if (loaded) return
        loaded = true
        _weather.value = WeatherParse.decodeCache(prefs.getString("cache", null))
    }

    fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isConfigured(): Boolean {
        val s = settings.current
        return (s.weatherLat != null && s.weatherLon != null) || hasLocationPermission()
    }

    /** Refreshes if the cache is older than [maxAgeMs] (or force). Returns true on success. */
    suspend fun refresh(force: Boolean = false, maxAgeMs: Long = 30 * 60_000L): Boolean = withContext(Dispatchers.IO) {
        loadCache()
        val s = settings.current
        val cached = _weather.value
        val now = System.currentTimeMillis()
        if (!force && cached != null && cached.celsius == s.useCelsius && now - cached.fetchedAt < maxAgeMs) return@withContext true
        val (lat, lon, place) = when {
            s.weatherLat != null && s.weatherLon != null -> Triple(s.weatherLat, s.weatherLon, s.weatherCity)
            else -> {
                val loc = roughLocation() ?: return@withContext false
                Triple(loc.latitude, loc.longitude, null)
            }
        }
        runCatching {
            val resp = client.get(WeatherParse.forecastUrl(lat, lon, s.useCelsius))
            if (!resp.status.isSuccess()) error("HTTP ${resp.status.value}")
            val w = WeatherParse.parseForecast(resp.bodyAsText(), s.useCelsius, place, now)
            prefs.edit { putString("cache", WeatherParse.encodeCache(w)) }
            _weather.value = w
            true
        }.getOrElse {
            Log.w(TAG, "weather refresh failed: ${it.javaClass.simpleName}")
            false
        }
    }

    /** Looks up a city name and saves it as the weather location. */
    suspend fun setCity(name: String): WeatherParse.Place? = withContext(Dispatchers.IO) {
        val place = runCatching {
            val resp = client.get(WeatherParse.geocodeUrl(name))
            if (!resp.status.isSuccess()) null else WeatherParse.parseGeocode(resp.bodyAsText())
        }.getOrNull() ?: return@withContext null
        settings.update { it.copy(weatherCity = place.name, weatherLat = place.lat, weatherLon = place.lon) }
        refresh(force = true)
        place
    }

    fun useMyLocation() {
        settings.update { it.copy(weatherCity = null, weatherLat = null, weatherLon = null) }
    }

    private suspend fun roughLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        @Suppress("MissingPermission")
        val last = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 6 * 60 * 60_000L) return last
        val fresh = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                @Suppress("MissingPermission")
                val ok = runCatching {
                    lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, context.mainExecutor) { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                }.isSuccess
                if (!ok && cont.isActive) cont.resume(null)
            }
        }
        return fresh ?: last
    }

    private companion object {
        const val TAG = "EnvWeather"
    }
}
