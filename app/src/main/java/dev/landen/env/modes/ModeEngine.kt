package dev.landen.env.modes

import dev.landen.env.notifications.model.Section
import java.time.DayOfWeek
import java.time.ZonedDateTime
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Home cards a mode can show, in its own order. */
enum class HomeCard(val title: String) {
    Weather("Weather, next to the clock"),
    Now("What's next (calendar)"),
    Todo("To-do"),
    Music("Music"),
    Today("Today's whole calendar");

    companion object {
        val DEFAULT_ORDER = listOf(Weather, Now, Todo, Music)
        fun parseList(csv: String?): List<HomeCard> =
            csv.orEmpty().split(',').mapNotNull { n -> entries.firstOrNull { it.name.equals(n.trim(), true) } }.distinct()
        fun encode(list: List<HomeCard>): String = list.joinToString(",") { it.name }
    }
}

enum class RuleType(val title: String) {
    Time("Time and days"),
    Calendar("Calendar keywords"),
    Wifi("Wi-Fi network"),
    Location("Place"),
    Bluetooth("Bluetooth device"),
}

/** A mode, as plain Kotlin (the Room entity converts to and from this). Names and looks are your call. */
data class Mode(
    val id: Long,
    val name: String,
    val accent: Long,
    val priority: Int,
    /** Null = use your main pinned apps. */
    val pinnedApps: List<String>?,
    val hiddenApps: Set<String>,
    /** Feed sections shown normally. The rest are tucked into "Held for later" while this mode is on. */
    val breakthrough: Set<Section>,
    val cards: List<HomeCard>,
    /** The fallback mode (Normal). Can't be deleted, has no rules. */
    val isDefault: Boolean,
    val sortOrder: Int = 0,
)

data class Rule(
    val id: Long,
    val modeId: Long,
    val type: RuleType,
    val enabled: Boolean = true,
    /** Time: ISO days 1 (Mon) .. 7 (Sun). Empty = every day. */
    val days: Set<Int> = emptySet(),
    /** Time: minutes after midnight. End before start = runs past midnight. */
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    /** Calendar: words in the event title. Wi-Fi: network name. Bluetooth: device name. Place: a label. */
    val text: String? = null,
    /** Calendar: only this calendar (null = any). */
    val calendarId: Long? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val radiusMeters: Int = 200,
)

/** What the phone knows right now. Anything unknown is null/empty and simply doesn't match. */
data class ModeContext(
    val now: ZonedDateTime,
    /** Events happening right now: (title, calendarId). */
    val currentEvents: List<Pair<String, Long>> = emptyList(),
    val wifiName: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val bluetoothNames: Set<String> = emptySet(),
)

data class ModePick(
    val mode: Mode,
    /** Ids of every rule that matched (any mode). When this set changes, a manual override ends. */
    val matchedRules: Set<Long>,
    val reason: String,
)

/**
 * Picks the mode: the highest-priority mode with a matching rule wins (a mode matches if any of
 * its rules match). No match = the default mode. Pure, so it's unit tested.
 */
object ModeEngine {

    /**
     * @param carried in the background Android hides where you are, so Wi-Fi and place rules can't be
     *   checked: those keep the answer they had last time (their ids are in here). Null = check everything.
     */
    fun pick(modes: List<Mode>, rules: List<Rule>, ctx: ModeContext, carried: Set<Long>? = null): ModePick? {
        if (modes.isEmpty()) return null
        val fallback = modes.firstOrNull { it.isDefault } ?: modes.minBy { it.priority }
        val matched = rules.filter { r ->
            r.enabled && if (carried != null && (r.type == RuleType.Wifi || r.type == RuleType.Location)) r.id in carried
            else runCatching { matches(r, ctx) }.getOrDefault(false)
        }
        val matchedIds = matched.map { it.id }.toSet()
        val byMode = matched.groupBy { it.modeId }
        val winner = modes
            .filter { !it.isDefault && byMode.containsKey(it.id) }
            .sortedWith(compareByDescending<Mode> { it.priority }.thenBy { it.sortOrder }.thenBy { it.id })
            .firstOrNull()
        return if (winner == null) {
            ModePick(fallback, matchedIds, "nothing else matches")
        } else {
            val rule = byMode.getValue(winner.id).first()
            ModePick(winner, matchedIds, describe(rule))
        }
    }

    /** "CSCE, RAIK, lecture" means any of those. */
    fun alternatives(text: String?): List<String> =
        text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun matches(r: Rule, ctx: ModeContext): Boolean = when (r.type) {
        RuleType.Time -> timeMatches(r, ctx.now)
        RuleType.Calendar -> {
            val words = alternatives(r.text)
            ctx.currentEvents.any { (title, cal) ->
                (r.calendarId == null || r.calendarId == cal) &&
                    (words.isEmpty() || words.any { title.contains(it, ignoreCase = true) })
            } && (words.isNotEmpty() || r.calendarId != null)
        }
        RuleType.Wifi -> {
            val have = ctx.wifiName?.trim()?.removeSurrounding("\"")
            have != null && alternatives(r.text).any { it.removeSurrounding("\"").equals(have, ignoreCase = true) }
        }
        RuleType.Location -> {
            val lat = r.lat
            val lon = r.lon
            val hereLat = ctx.lat
            val hereLon = ctx.lon
            lat != null && lon != null && hereLat != null && hereLon != null &&
                distanceMeters(lat, lon, hereLat, hereLon) <= r.radiusMeters
        }
        RuleType.Bluetooth -> {
            val want = alternatives(r.text)
            ctx.bluetoothNames.any { have -> want.any { it.equals(have.trim(), ignoreCase = true) } }
        }
    }

    fun timeMatches(r: Rule, now: ZonedDateTime): Boolean {
        val minute = now.hour * 60 + now.minute
        val today = now.dayOfWeek.value
        val yesterday = now.dayOfWeek.minus(1).value
        fun dayOk(d: Int) = r.days.isEmpty() || d in r.days
        val start = r.startMinute.coerceIn(0, 1439)
        val end = r.endMinute.coerceIn(0, 1440)
        return when {
            start == end -> dayOk(today) // all day
            start < end -> dayOk(today) && minute >= start && minute < end
            // Past midnight: the days list means the day it starts.
            else -> (dayOk(today) && minute >= start) || (dayOk(yesterday) && minute < end)
        }
    }

    /** The next moment a time rule can start or end, or null with no time rules. */
    fun nextTimeChange(rules: List<Rule>, now: ZonedDateTime): ZonedDateTime? {
        val minutes = rules.filter { it.enabled && it.type == RuleType.Time && it.startMinute != it.endMinute }
            .flatMap { listOf(it.startMinute, it.endMinute % 1440) }.toSet()
        return minutes.map { m ->
            val today = now.toLocalDate().atTime(m / 60, m % 60).atZone(now.zone)
            if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(m / 60, m % 60).atZone(now.zone)
        }.minOrNull()
    }

    fun describe(r: Rule): String = when (r.type) {
        RuleType.Time -> "${daysText(r.days)} ${clock(r.startMinute)}–${clock(r.endMinute)}"
        RuleType.Calendar -> r.text.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.let { words ->
            if (words.isEmpty()) "during any timed calendar event" else "during an event named with " + words.joinToString(", ")
        }
        RuleType.Wifi -> "on Wi-Fi ${r.text.orEmpty()}"
        RuleType.Location -> "near ${r.text?.ifBlank { null } ?: "a saved place"} (${r.radiusMeters} m)"
        RuleType.Bluetooth -> "connected to ${r.text.orEmpty()}"
    }

    fun daysText(days: Set<Int>): String = when {
        days.isEmpty() || days.size == 7 -> "Every day"
        days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
        days == setOf(6, 7) -> "Weekends"
        else -> days.sorted().joinToString(" ") { DayOfWeek.of(it).name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() } }
    }

    fun clock(minute: Int): String {
        val m = minute.coerceIn(0, 1440) % 1440
        val h = m / 60
        val mm = m % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        val ampm = if (h < 12) "AM" else "PM"
        return if (mm == 0) "$h12 $ampm" else "$h12:${mm.toString().padStart(2, '0')} $ampm"
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}

/**
 * Manual override: lasts until the set of matching rules changes (an event ends, you leave the
 * Wi-Fi) or you clear it.
 */
object ModeOverride {
    fun stillValid(signatureAtOverride: Set<Long>, matchedNow: Set<Long>): Boolean = signatureAtOverride == matchedNow
}

/**
 * Starter modes (rename/cut freely). Only Normal has no rules: it's on when no other mode is.
 * Class lets every Feed section through like normal (your call, Dec 18): it changes Home, not the Feed.
 */
object StarterModes {
    const val MAIN_COLOR = 0xFF8AB4F8
    const val MAIN = "Normal"
    const val MORNING = "Morning"
    const val WIND_DOWN = "Wind-down"

    val normal = Mode(0, MAIN, MAIN_COLOR, 0, null, emptySet(), Section.entries.toSet(), HomeCard.DEFAULT_ORDER, isDefault = true, sortOrder = 0)
    val morning = Mode(0, MORNING, 0xFFFCAD70, 20, null, emptySet(), Section.entries.toSet(), listOf(HomeCard.Weather, HomeCard.Today, HomeCard.Todo, HomeCard.Music), false, 1)
    private val windDown = Mode(0, WIND_DOWN, 0xFFC58AF9, 20, null, emptySet(), setOf(Section.People), listOf(HomeCard.Todo, HomeCard.Music, HomeCard.Weather), false, 2)

    fun all(): List<Mode> = listOf(normal, morning, windDown)

    /** 6 to 10 every morning, until you change it. */
    fun morningRule(modeId: Long) = Rule(0, modeId, RuleType.Time, days = emptySet(), startMinute = 6 * 60, endMinute = 10 * 60)

    /** Starting rules, all editable. Wind-down is 11 PM to 6 AM every night. */
    fun rules(idByName: Map<String, Long>): List<Rule> = buildList {
        idByName[MORNING]?.let { add(morningRule(it)) }
        idByName[WIND_DOWN]?.let { add(Rule(0, it, RuleType.Time, days = emptySet(), startMinute = 23 * 60, endMinute = 6 * 60)) }
    }
}
