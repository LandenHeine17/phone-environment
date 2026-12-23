package dev.landen.env.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** What goes where on the day, week and month pages. */
class CalendarGridTest {
    private val zone = ZoneId.of("America/Denver")
    private val sunday = DayOfWeek.SUNDAY
    private val wed = LocalDate.of(2026, 12, 23)
    private fun at(day: LocalDate, hour: Int, min: Int = 0) = day.atTime(hour, min).atZone(zone).toInstant().toEpochMilli()
    private fun utc(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun event(id: Long, begin: Long, end: Long, allDay: Boolean = false) = CalendarEvent(id, "Event $id", begin, end, allDay, 1, null, null)
    private fun blocks(vararg e: CalendarEvent, day: LocalDate = wed) = CalendarGrid.day(e.toList(), day, zone).blocks

    @Test
    fun weeksAndMonthsAreWhole() {
        assertEquals(LocalDate.of(2026, 12, 20)..LocalDate.of(2026, 12, 26), CalendarGrid.week(wed, sunday).let { it.first()..it.last() })
        assertEquals(LocalDate.of(2026, 12, 21), CalendarGrid.week(wed, DayOfWeek.MONDAY).first())
        val month = CalendarGrid.month(wed, sunday)
        assertEquals(LocalDate.of(2026, 11, 29), month.first().first())
        assertEquals(LocalDate.of(2027, 1, 2), month.last().last())
        assertEquals(5, month.size)
        assertEquals("a February that fits exactly", 4, CalendarGrid.month(LocalDate.of(2026, 2, 10), sunday).size)
        assertTrue((1..24).all { m -> CalendarGrid.month(wed.plusMonths(m.toLong()), sunday).flatten().containsAll(listOf(wed.plusMonths(m.toLong()).withDayOfMonth(1), wed.plusMonths(m.toLong() + 1).withDayOfMonth(1).minusDays(1))) })
    }

    @Test
    fun theArrowsMoveOnePage() {
        assertEquals(wed.plusDays(1), CalendarGrid.step(CalendarView.Day, wed, 1))
        assertEquals(wed.minusDays(7), CalendarGrid.step(CalendarView.Week, wed, -1))
        assertEquals(LocalDate.of(2027, 2, 1), CalendarGrid.step(CalendarView.Month, LocalDate.of(2027, 1, 31), 1))
    }

    @Test
    fun titles() {
        fun title(v: CalendarView, d: LocalDate) = CalendarGrid.title(v, d, sunday, Locale.US)
        assertEquals("Wed, Dec 23", title(CalendarView.Day, wed))
        assertEquals("Dec 20 – 26", title(CalendarView.Week, wed))
        assertEquals("Dec 27 – Jan 2", title(CalendarView.Week, wed.plusDays(7)))
        assertEquals("December 2026", title(CalendarView.Month, wed))
    }

    @Test
    fun eventsAtTheSameTimeSitSideBySide() {
        val lab = event(1, at(wed, 9), at(wed, 11))
        val call = event(2, at(wed, 10), at(wed, 10, 30))
        val gym = event(3, at(wed, 10, 30), at(wed, 11, 30))
        val dinner = event(4, at(wed, 18), at(wed, 19))
        val b = blocks(dinner, gym, call, lab).associateBy { it.event.id }
        assertEquals(CalendarGrid.Block(lab, 540, 660, 0, 2), b[1])
        assertEquals("after the call, in its lane", 1 to 1, b[2]!!.lane to b[3]!!.lane)
        assertEquals("alone, so it has the full width", 0 to 1, b[4]!!.lane to b[4]!!.lanes)
        // No two blocks ever cover each other.
        val all = b.values.toList()
        for (x in all) for (y in all) if (x !== y && x.lane == y.lane) assertTrue(x.to <= y.from || y.to <= x.from)
    }

    @Test
    fun shortThingsAndDeadlinesStillHaveABlock() {
        val due = event(1, at(wed, 23, 59), at(wed, 23, 59))
        assertEquals(CalendarGrid.DAY - CalendarGrid.SHORTEST to CalendarGrid.DAY, blocks(due).single().let { it.from to it.to })
        val quick = event(2, at(wed, 9), at(wed, 9, 5))
        assertEquals(540 to 570, blocks(quick).single().let { it.from to it.to })
        val midnight = event(3, at(wed, 0), at(wed, 0))
        assertEquals("due at midnight sits on the day that starts then", 1, blocks(midnight).size)
        assertEquals(0, blocks(midnight, day = wed.minusDays(1)).size)
    }

    @Test
    fun somethingPastMidnightIsOnBothDays() {
        val late = event(1, at(wed, 22), at(wed.plusDays(1), 1))
        assertEquals(1320 to 1440, blocks(late).single().let { it.from to it.to })
        assertEquals(0 to 60, blocks(late, day = wed.plusDays(1)).single().let { it.from to it.to })
        val untilMidnight = event(2, at(wed, 22), at(wed.plusDays(1), 0))
        assertEquals("not on the next day", 0, blocks(untilMidnight, day = wed.plusDays(1)).size)
    }

    @Test
    fun allDayAndDaysLongThingsGoOnTop() {
        val break_ = event(1, utc(wed.minusDays(2)), utc(wed.plusDays(1)), allDay = true) // ends with Wednesday
        val trip = event(2, at(wed, 8), at(wed.plusDays(2), 20))
        val today = CalendarGrid.day(listOf(trip, break_), wed, zone)
        assertEquals(listOf(1L, 2L), today.allDay.map { it.id })
        assertTrue(today.blocks.isEmpty())
        assertEquals(listOf(2L), CalendarGrid.day(listOf(trip, break_), wed.plusDays(1), zone).allDay.map { it.id })
        assertTrue(CalendarGrid.day(listOf(break_), wed.minusDays(3), zone).allDay.isEmpty())
    }

    @Test
    fun aDayWhenTheClockChangesStillLinesUp() {
        val spring = LocalDate.of(2026, 3, 8) // 2 AM becomes 3 AM
        assertEquals(540 to 600, blocks(event(1, at(spring, 9), at(spring, 10)), day = spring).single().let { it.from to it.to })
        val fall = LocalDate.of(2026, 11, 1)
        assertEquals(1080 to 1140, blocks(event(1, at(fall, 18), at(fall, 19)), day = fall).single().let { it.from to it.to })
    }
}
