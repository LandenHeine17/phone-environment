package dev.landen.env.cards

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The ways to look at the calendar in Plans. The names are saved, so keep them. */
enum class CalendarView { Day, Week, Month, List }

/** Works out what goes where on the day, week and month pages. Plain Kotlin, tested. */
object CalendarGrid {
    const val DAY = 24 * 60

    /** Shorter events, and deadlines that take no time at all, still get a block you can read and tap. */
    const val SHORTEST = 30

    /** An event's block on one day, in minutes from midnight, in lane [lane] of [lanes] side by side. */
    data class Block(val event: CalendarEvent, val from: Int, val to: Int, val lane: Int, val lanes: Int)

    /** One day: what goes along the top, and the blocks under it. */
    data class Day(val allDay: List<CalendarEvent>, val blocks: List<Block>)

    fun week(day: LocalDate, first: DayOfWeek): List<LocalDate> =
        day.with(TemporalAdjusters.previousOrSame(first)).let { start -> List(7) { start.plusDays(it.toLong()) } }

    /** The month [day] is in, as whole weeks. */
    fun month(day: LocalDate, first: DayOfWeek): List<List<LocalDate>> {
        val last = day.with(TemporalAdjusters.lastDayOfMonth())
        return generateSequence(week(day.withDayOfMonth(1), first)) { w -> week(w.last().plusDays(1), first) }.takeWhile { it.first() <= last }.toList()
    }

    /** Every day on the page. */
    fun days(view: CalendarView, day: LocalDate, first: DayOfWeek): List<LocalDate> = when (view) {
        CalendarView.Day -> listOf(day)
        CalendarView.Week -> week(day, first)
        CalendarView.Month -> month(day, first).flatten()
        CalendarView.List -> List(8) { day.plusDays(it.toLong()) }
    }

    /** The next page ([by] = 1) or the one before (-1). */
    fun step(view: CalendarView, day: LocalDate, by: Long): LocalDate = when (view) {
        CalendarView.Day -> day.plusDays(by)
        CalendarView.Week -> day.plusWeeks(by)
        CalendarView.Month -> day.withDayOfMonth(1).plusMonths(by)
        CalendarView.List -> day
    }

    /** "Wed, Dec 23", "Dec 20 – 26", "Dec 27 – Jan 2" or "December 2026". */
    fun title(view: CalendarView, day: LocalDate, first: DayOfWeek, locale: Locale): String {
        fun f(pattern: String, d: LocalDate) = DateTimeFormatter.ofPattern(pattern, locale).format(d)
        return when (view) {
            CalendarView.Day -> f("EEE, MMM d", day)
            CalendarView.Week -> week(day, first).let { w ->
                "${f("MMM d", w.first())} – ${f(if (w.first().month == w.last().month) "d" else "MMM d", w.last())}"
            }
            CalendarView.Month -> f("LLLL yyyy", day)
            CalendarView.List -> "Next 7 days"
        }
    }

    fun day(events: List<CalendarEvent>, day: LocalDate, zone: ZoneId): Day {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val (top, timed) = events
            .filter { e -> if (e.allDay) day in CalendarDays.firstDay(e, zone)..CalendarDays.lastDay(e) else e.begin < end && (e.end > start || e.begin >= start) }
            .partition { it.allDay || it.end - it.begin >= DAY * 60_000L }
        fun minute(at: Long): Int = when {
            at <= start -> 0
            at >= end -> DAY
            // The clock's own time, so a day when it changes still lines up with the hours.
            else -> Instant.ofEpochMilli(at).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
        }
        val placed = timed.map { e ->
            val from = minute(e.begin).coerceAtMost(DAY - SHORTEST)
            Triple(e, from, maxOf(minute(e.end), from + SHORTEST))
        }.sortedWith(compareBy({ it.second }, { -it.third }))
        return Day(top.sortedWith(compareBy({ it.begin }, { it.title })), lanes(placed))
    }

    /** Events at the same time sit side by side: each takes the first free lane, and a bunch that touches shares its width. */
    private fun lanes(placed: List<Triple<CalendarEvent, Int, Int>>): List<Block> {
        val out = ArrayList<Block>()
        val bunch = ArrayList<Block>()
        val ends = ArrayList<Int>()
        fun close() {
            out += bunch.map { it.copy(lanes = ends.size) }
            bunch.clear()
            ends.clear()
        }
        for ((e, from, to) in placed) {
            if (ends.isNotEmpty() && from >= ends.max()) close()
            var lane = ends.indexOfFirst { it <= from }
            if (lane < 0) {
                lane = ends.size
                ends += to
            } else ends[lane] = to
            bunch += Block(e, from, to, lane, 1)
        }
        close()
        return out
    }
}
