package dev.landen.env.alarms

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One time an alarm rings: which day it's for, and the moment. */
data class Occurrence(val day: Long, val at: Long)

/** When alarms ring, and how that's said. Pure, tested. */
object AlarmTimes {

    /**
     * [hour]:[minute] on [day], as a moment. When the clocks go forward over it, it's the moment they
     * change (2:30 rings as it turns 3:00). When they go back and it comes twice, it's the first one.
     */
    fun moment(day: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        val local = LocalDate.ofEpochDay(day).atTime(hour, minute)
        val offsets = zone.rules.getValidOffsets(local)
        return if (offsets.isEmpty()) zone.rules.getTransition(local).instant.toEpochMilli() else local.toInstant(offsets.first()).toEpochMilli()
    }

    fun day(at: Long, zone: ZoneId): Long = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()

    /** The next time after [now], leaving out [ranAt] (it just rang; a time zone change must not ring it again the same morning). */
    fun next(a: Alarm, now: Long, zone: ZoneId, ranAt: Long = 0): Occurrence? {
        fun fits(at: Long) = at > now && (ranAt == 0L || kotlin.math.abs(at - ranAt) > SAME_MORNING)
        if (!a.repeats) return Occurrence(a.onceDay, moment(a.onceDay, a.hour, a.minute, zone)).takeIf { it.at > now }
        val today = day(now, zone)
        // Two weeks: enough for one day a week that's also skipped.
        for (d in today..today + 15) {
            if (LocalDate.ofEpochDay(d).dayOfWeek.value !in a.days || d == a.skipDay) continue
            val at = moment(d, a.hour, a.minute, zone)
            if (fits(at)) return Occurrence(d, at)
        }
        return null
    }

    /** The day a one-time alarm set now rings: today if that's still to come, else tomorrow. */
    fun onceDay(hour: Int, minute: Int, now: Long, zone: ZoneId): Long {
        val today = day(now, zone)
        return if (moment(today, hour, minute, zone) > now) today else today + 1
    }

    /** "7 h 12 min", "3 days 2 h", "less than a minute". */
    fun until(now: Long, at: Long): String {
        val min = ((at - now + 59_999) / 60_000).coerceAtLeast(0)
        val d = min / 1440
        val h = min % 1440 / 60
        val m = min % 60
        return when {
            at - now < 60_000 -> "less than a minute"
            d > 0 -> listOfNotNull(if (d == 1L) "1 day" else "$d days", if (h > 0) "$h h" else null).joinToString(" ")
            else -> listOfNotNull(if (h > 0) "$h h" else null, if (m > 0) "$m min" else null).joinToString(" ")
        }
    }

    fun clock(hour: Int, minute: Int, h24: Boolean): String =
        LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", Locale.US))

    fun clock(at: Long, h24: Boolean, zone: ZoneId): String = Instant.ofEpochMilli(at).atZone(zone).let { clock(it.hour, it.minute, h24) }

    private val WEEKDAYS = setOf(1, 2, 3, 4, 5)
    private val WEEKEND = setOf(6, 7)

    /** "Weekdays", "Mon, Wed, Fri", "Tomorrow", "Sat, Jan 2". */
    fun days(a: Alarm, now: Long, zone: ZoneId): String = when {
        a.days.size == 7 -> "Every day"
        a.days == WEEKDAYS -> "Weekdays"
        a.days == WEEKEND -> "Weekends"
        a.repeats -> a.days.sorted().joinToString(", ") { short(it) }
        !a.on -> "Once"
        else -> dayName(a.onceDay, now, zone)
    }

    fun dayName(day: Long, now: Long, zone: ZoneId): String = when (day - day(now, zone)) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    }

    fun short(day: Int): String = java.time.DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, Locale.US)

    fun now(): ZonedDateTime = ZonedDateTime.now()

    private const val SAME_MORNING = 12 * 3_600_000L
}
