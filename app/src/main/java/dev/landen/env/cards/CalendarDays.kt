package dev.landen.env.cards

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Sorts events under their day for the Calendar room. Plain Kotlin, tested. */
object CalendarDays {
    /** What's still on or coming up, by day. Something that started earlier and is still going sits under today. */
    fun group(events: List<CalendarEvent>, now: Long, zone: ZoneId): Map<LocalDate, List<CalendarEvent>> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return events
            .filter { e -> if (e.allDay) lastDay(e) >= today else e.end > now }
            .groupBy { e -> maxOf(firstDay(e, zone), today) }
            .toSortedMap()
    }

    /** Started before today, so its start time says nothing useful. */
    fun startedEarlier(e: CalendarEvent, now: Long, zone: ZoneId): Boolean =
        firstDay(e, zone) < Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    private fun firstDay(e: CalendarEvent, zone: ZoneId): LocalDate =
        if (e.allDay) NowCardLogic.allDayDate(e) else Instant.ofEpochMilli(e.begin).atZone(zone).toLocalDate()

    /** All-day events run from midnight to midnight UTC, whatever zone the phone is in. */
    private fun lastDay(e: CalendarEvent): LocalDate =
        Instant.ofEpochMilli(maxOf(e.end - 1, e.begin)).atZone(ZoneOffset.UTC).toLocalDate()
}
