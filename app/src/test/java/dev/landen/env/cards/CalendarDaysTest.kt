package dev.landen.env.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Events that run over several days in the Calendar room. */
class CalendarDaysTest {
    private val zone = ZoneId.of("America/Chicago")
    private val today = LocalDate.of(2026, 12, 22)
    private fun at(day: Int, hour: Int) = LocalDate.of(2026, 12, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun utc(day: Int) = LocalDate.of(2026, 12, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun event(id: Long, begin: Long, end: Long, allDay: Boolean = false) = CalendarEvent(id, "Event $id", begin, end, allDay, 1, null, null)
    private val now = at(22, 15)

    @Test
    fun aTripThatStartedYesterdayIsStillThereToday() {
        val trip = event(1, utc(21), utc(24), allDay = true)
        val overnight = event(2, at(21, 20), at(22, 18))
        val days = CalendarDays.group(listOf(trip, overnight), now, zone)
        assertEquals(mapOf(today to listOf(trip, overnight)), days)
        assertTrue(CalendarDays.startedEarlier(trip, now, zone))
        assertFalse(CalendarDays.startedEarlier(event(3, at(22, 16), at(22, 17)), now, zone))
    }

    @Test
    fun finishedThingsAreGoneAndTheRestIsInOrder() {
        val over = event(1, at(22, 9), at(22, 10))
        val lastAllDay = event(2, utc(20), utc(22), allDay = true) // ended last night
        val tomorrow = event(3, at(23, 9), at(23, 10))
        val tonight = event(4, at(22, 19), at(22, 20))
        val days = CalendarDays.group(listOf(over, lastAllDay, tomorrow, tonight), now, zone)
        assertEquals(listOf(today, today.plusDays(1)), days.keys.toList())
        assertEquals(listOf(tonight), days[today])
    }

    @Test
    fun todayListsWhatsLeftWithAllDayFirst() {
        val over = event(1, at(22, 9), at(22, 10))
        val going = event(2, at(22, 14), at(22, 16))
        val due = event(3, at(22, 23), at(22, 23))
        val holiday = event(4, utc(22), utc(23), allDay = true)
        val evening = event(5, at(22, 19), at(22, 20))
        val tomorrow = event(6, at(23, 9), at(23, 10))
        val lines = CalendarDays.today(listOf(over, going, due, holiday, evening, tomorrow), now, zone) { "t${(it - at(22, 0)) / 3_600_000}" }
        assertEquals(listOf("All day" to 4L, "Now" to 2L, "t19" to 5L, "Due t23" to 3L), lines.map { it.time to it.event.id })
        assertTrue(CalendarDays.today(listOf(over, tomorrow), now, zone) { "" }.isEmpty())
    }
}
