package dev.landen.env.cards

import org.json.JSONObject
import kotlin.math.roundToInt

/** Cached weather. Plain Kotlin; parsed from Open-Meteo's JSON. */
data class Weather(
    val temperature: Double,
    val high: Double?,
    val low: Double?,
    val code: Int,
    val isDay: Boolean,
    val celsius: Boolean,
    val place: String?,
    val fetchedAt: Long,
) {
    val condition: String get() = WeatherParse.describe(code)
    fun temp(v: Double): String = "${v.roundToInt()}°"
}

object WeatherParse {

    fun forecastUrl(lat: Double, lon: Double, celsius: Boolean): String {
        // Rounded to ~1 km: plenty for weather, less precise than your real location.
        val la = "%.2f".format(java.util.Locale.US, lat)
        val lo = "%.2f".format(java.util.Locale.US, lon)
        val unit = if (celsius) "celsius" else "fahrenheit"
        return "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo" +
            "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min" +
            "&temperature_unit=$unit&timezone=auto&forecast_days=1"
    }

    fun geocodeUrl(city: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" +
            java.net.URLEncoder.encode(city.trim(), "UTF-8")

    fun parseForecast(json: String, celsius: Boolean, place: String?, now: Long): Weather {
        val o = JSONObject(json)
        val cur = o.getJSONObject("current")
        val daily = o.optJSONObject("daily")
        return Weather(
            temperature = cur.getDouble("temperature_2m"),
            high = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.takeIf { !it.isNaN() },
            low = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.takeIf { !it.isNaN() },
            code = cur.optInt("weather_code", 0),
            isDay = cur.optInt("is_day", 1) == 1,
            celsius = celsius,
            place = place,
            fetchedAt = now,
        )
    }

    data class Place(val name: String, val lat: Double, val lon: Double)

    fun parseGeocode(json: String): Place? {
        val r = JSONObject(json).optJSONArray("results")?.optJSONObject(0) ?: return null
        val admin = r.optString("admin1").takeIf { it.isNotBlank() }
        val name = listOfNotNull(r.optString("name").takeIf { it.isNotBlank() }, admin).joinToString(", ")
        return Place(name, r.getDouble("latitude"), r.getDouble("longitude"))
    }

    fun encodeCache(w: Weather): String = JSONObject().apply {
        put("t", w.temperature); putOpt("h", w.high); putOpt("l", w.low); put("c", w.code)
        put("d", w.isDay); put("u", w.celsius); putOpt("p", w.place); put("f", w.fetchedAt)
    }.toString()

    fun decodeCache(s: String?): Weather? = runCatching {
        val o = JSONObject(s ?: return null)
        Weather(
            temperature = o.getDouble("t"),
            high = if (o.has("h")) o.getDouble("h") else null,
            low = if (o.has("l")) o.getDouble("l") else null,
            code = o.getInt("c"),
            isDay = o.optBoolean("d", true),
            celsius = o.optBoolean("u", false),
            place = o.optString("p").takeIf { it.isNotBlank() },
            fetchedAt = o.getLong("f"),
        )
    }.getOrNull()

    /** WMO weather codes. */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorms"
        96, 99 -> "Thunderstorms, hail"
        else -> "—"
    }
}
