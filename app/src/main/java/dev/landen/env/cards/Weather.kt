package dev.landen.env.cards

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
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
    /** The next day or so, an hour at a time. Empty in a cache saved before this existed. */
    val hours: List<Hour> = emptyList(),
    /** Today and the days after it. */
    val days: List<Day> = emptyList(),
) {
    data class Hour(val at: Long, val temperature: Double, val code: Int)
    data class Day(val date: LocalDate, val high: Double, val low: Double, val code: Int)

    /** The hours still ahead, starting with the one it is now. */
    fun nextHours(now: Long, count: Int): List<Hour> = hours.filter { it.at > now - 3_600_000L }.take(count)

    /** The days after today. */
    fun nextDays(today: LocalDate, count: Int): List<Day> = days.filter { it.date > today }.take(count)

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
            "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&temperature_unit=$unit&timezone=auto&forecast_days=6"
    }

    /** One word that fits under an hour. */
    fun short(code: Int): String = when (code) {
        0, 1 -> "Clear"
        2 -> "Partly"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77, 85, 86 -> "Snow"
        in 80..82 -> "Rain"
        95, 96, 99 -> "Storms"
        else -> ""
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
            hours = runCatching { hours(o, now) }.getOrDefault(emptyList()),
            days = runCatching { days(daily) }.getOrDefault(emptyList()),
        )
    }

    /** Only the next 30 hours are kept: enough for the panel, however old the saved copy gets overnight. */
    private fun hours(o: JSONObject, now: Long): List<Weather.Hour> {
        val h = o.optJSONObject("hourly") ?: return emptyList()
        val zone = ZoneOffset.ofTotalSeconds(o.optInt("utc_offset_seconds", 0))
        val time = h.getJSONArray("time")
        val temp = h.getJSONArray("temperature_2m")
        val code = h.optJSONArray("weather_code")
        return (0 until time.length()).mapNotNull { i ->
            if (temp.isNull(i)) return@mapNotNull null
            Weather.Hour(LocalDateTime.parse(time.getString(i)).toInstant(zone).toEpochMilli(), temp.getDouble(i), code?.optInt(i) ?: 0)
        }.filter { it.at > now - 3_600_000L }.take(30)
    }

    private fun days(d: JSONObject?): List<Weather.Day> {
        val time = d?.optJSONArray("time") ?: return emptyList()
        val hi = d.getJSONArray("temperature_2m_max")
        val lo = d.getJSONArray("temperature_2m_min")
        val code = d.optJSONArray("weather_code")
        return (0 until time.length()).mapNotNull { i ->
            if (hi.isNull(i) || lo.isNull(i)) null else Weather.Day(LocalDate.parse(time.getString(i)), hi.getDouble(i), lo.getDouble(i), code?.optInt(i) ?: 0)
        }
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
        put("hr", JSONArray(w.hours.map { JSONArray(listOf(it.at, it.temperature, it.code)) }))
        put("dy", JSONArray(w.days.map { JSONArray(listOf(it.date.toEpochDay(), it.high, it.low, it.code)) }))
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
            hours = rows(o, "hr").map { Weather.Hour(it.getLong(0), it.getDouble(1), it.getInt(2)) },
            days = rows(o, "dy").map { Weather.Day(LocalDate.ofEpochDay(it.getLong(0)), it.getDouble(1), it.getDouble(2), it.getInt(3)) },
        )
    }.getOrNull()

    private fun rows(o: JSONObject, key: String): List<JSONArray> =
        o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it) } }.orEmpty()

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
