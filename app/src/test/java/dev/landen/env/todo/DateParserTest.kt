package dev.landen.env.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class DateParserTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun at(s: String): ZonedDateTime = LocalDateTime.parse(s).atZone(zone)
    private fun parse(text: String, posted: String) = DateParser.parse(text, at(posted))
    private fun local(text: String, posted: String) = parse(text, posted)?.at?.withZoneSameInstant(zone)?.toLocalDateTime()

    // Dec 18, 2026 is a Friday.

    @Test fun weekdayLaterThisWeek() {
        assertEquals(LocalDateTime.parse("2026-12-18T23:59"), local("HW3 is due Friday at 11:59pm", "2026-12-16T10:00"))
    }

    @Test fun weekdayOnTheSameDayWithTimeStillAheadIsToday() {
        assertEquals(LocalDateTime.parse("2026-12-18T23:59"), local("due Friday at 11:59pm", "2026-12-18T09:00"))
    }

    @Test fun weekdayOnTheSameDayWithTimePassedIsNextWeek() {
        assertEquals(LocalDateTime.parse("2026-12-25T08:00"), local("meeting Friday at 8am", "2026-12-18T09:00"))
    }

    @Test fun weekdayWithoutTimeIsEndOfDay() {
        val p = parse("bring laptops Thursday", "2026-12-16T10:00")!!
        assertEquals(LocalDateTime.parse("2026-12-17T23:59"), p.at.toLocalDateTime())
        assertFalse(p.hasTime)
    }

    @Test fun nextWeekdayMeansNextWeek() {
        assertEquals(LocalDateTime.parse("2026-12-25T23:59"), local("fill out the survey by next Friday", "2026-12-16T10:00"))
        // On a Sunday, "next Monday" is the next day's week (the following ISO week).
        assertEquals(LocalDateTime.parse("2026-12-21T23:59"), local("next Monday", "2026-12-20T10:00"))
    }

    @Test fun yearRollover() {
        assertEquals(LocalDateTime.parse("2027-01-05T23:59"), local("dues are due 1/5", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2027-01-08T17:00"), local("due Jan 8 at 5pm", "2026-12-28T10:00"))
    }

    @Test fun recentPastDateStaysThisYear() {
        assertEquals(LocalDateTime.parse("2026-12-10T23:59"), local("was due 12/10", "2026-12-16T10:00"))
    }

    @Test fun tonightAndTomorrow() {
        assertEquals(LocalDateTime.parse("2026-12-16T21:00"), local("can you bring it tonight", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-16T22:30"), local("tonight at 10:30pm", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-17T17:00"), local("due tomorrow by 5pm", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-17T23:59"), local("tmrw", "2026-12-16T10:00"))
    }

    @Test fun timeOnly() {
        assertEquals(LocalDateTime.parse("2026-12-16T23:59"), local("submit by 11:59pm", "2026-12-16T10:00"))
        // Already passed today: tomorrow.
        assertEquals(LocalDateTime.parse("2026-12-17T08:00"), local("at 8am", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-16T12:00"), local("lunch at noon", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-16T17:00"), local("17:00 sharp", "2026-12-16T10:00"))
    }

    @Test fun monthNames() {
        assertEquals(LocalDateTime.parse("2026-12-19T23:59"), local("Assignment 5 is due Dec 19 at 11:59 PM", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-22T23:59"), local("by December 22nd", "2026-12-16T10:00"))
    }

    @Test fun numericDateWithYearAndTime() {
        assertEquals(LocalDateTime.parse("2026-12-22T09:30"), local("appointment 12/22 at 9:30 AM", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2027-02-03T23:59"), local("due 2/3/2027", "2026-12-16T10:00"))
    }

    @Test fun inDaysAndEndOfDay() {
        assertEquals(LocalDateTime.parse("2026-12-19T23:59"), local("due in 3 days", "2026-12-16T10:00"))
        assertEquals(LocalDateTime.parse("2026-12-16T23:59"), local("send it by end of day", "2026-12-16T10:00"))
    }

    @Test fun dstSpringForwardGapGoesToTheLaterTime() {
        // March 8, 2026: 2:00 to 3:00 AM doesn't exist in Chicago.
        val p = parse("due Sunday at 2:30am", "2026-03-06T10:00")!!
        assertEquals(LocalDateTime.parse("2026-03-08T03:30"), p.at.toLocalDateTime())
    }

    @Test fun dstFallBackOverlapTakesTheLaterOffset() {
        // Nov 1, 2026: 1:00 to 2:00 AM happens twice; take the second (standard time, -06:00).
        val p = parse("due Sunday at 1:30am", "2026-10-30T10:00")!!
        assertEquals(LocalDateTime.parse("2026-11-01T01:30"), p.at.toLocalDateTime())
        assertEquals(-6 * 3600, p.at.offset.totalSeconds)
    }

    @Test fun noDateMeansNull() {
        assertNull(parse("hey what's up", "2026-12-16T10:00"))
        assertNull(parse("HW3 posted", "2026-12-16T10:00"))
        assertNull(parse("room 115 at 3", "2026-12-16T10:00"))
    }

    @Test fun ambiguousShortWordsAreNotDays() {
        assertNull(parse("sat in the back of class", "2026-12-16T10:00"))
        assertNull(parse("the sun is out", "2026-12-16T10:00"))
        assertNotNull(parse("see you Sat", "2026-12-16T10:00"))
    }

    @Test fun phraseIsShown() {
        val p = parse("HW3 is due Friday at 11:59pm", "2026-12-16T10:00")!!
        assertEquals("Friday 11:59pm", p.phrase)
        assertTrue(p.hasTime)
    }
}

class TodoFormatTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private val now = ms("2026-12-16T10:00") // Wednesday

    @Test fun readsNaturally() {
        assertEquals("Today 5:00 PM", TodoFormat.due(ms("2026-12-16T17:00"), true, now, zone))
        assertEquals("Today", TodoFormat.due(ms("2026-12-16T23:59"), true, now, zone))
        assertEquals("Tomorrow", TodoFormat.due(ms("2026-12-17T23:59"), false, now, zone))
        assertEquals("Fri 9:30 AM", TodoFormat.due(ms("2026-12-18T09:30"), true, now, zone))
        assertEquals("Dec 30", TodoFormat.due(ms("2026-12-30T23:59"), false, now, zone))
        assertEquals("Overdue · Dec 10", TodoFormat.due(ms("2026-12-10T23:59"), false, now, zone))
        assertEquals(null, TodoFormat.due(null, false, now, zone))
    }

    /** Android's "Your time zone changed" notification used to read as 7 AM. */
    @Test fun aTimeZonesOffsetIsNotATime() {
        for (zone in listOf("Mountain Standard Time (GMT-07:00)", "Central Standard Time (GMT-06:00)", "Central Time (UTC-6)", "India Standard Time (GMT+05:30)", "Mountain Time (GMT\u221207:00)", "Greenwich Mean Time (GMT+00:00)")) {
            assertNull(zone, parse("You're now in $zone", "2026-12-27T22:40"))
        }
        assertEquals(LocalDateTime.parse("2026-12-28T15:00"), local("call tomorrow at 3pm GMT-7", "2026-12-27T12:00"))
        assertEquals(LocalDateTime.parse("2026-12-28T10:00"), local("10:00 tomorrow (+05:30)", "2026-12-27T12:00"))
        assertEquals("a range stays one", LocalDateTime.parse("2026-12-28T15:00"), local("tomorrow 15:00-17:00", "2026-12-27T12:00"))
    }

    @Test fun aDayWithoutATimeStaysThatDayAfterYouTravel() {
        val mountain = ZoneId.of("America/Denver")
        val due = DateParser.parse("library book due tomorrow", LocalDateTime.parse("2026-12-27T12:00").atZone(mountain))!!.at.toInstant().toEpochMilli()
        fun shown(at: String, z: ZoneId) = TodoFormat.due(due, false, LocalDateTime.parse(at).atZone(z).toInstant().toEpochMilli(), z)
        assertEquals("Today", shown("2026-12-28T09:00", mountain))
        assertEquals("Today", shown("2026-12-28T09:00", zone))
        assertEquals("Tomorrow", shown("2026-12-27T20:00", zone))
    }
}
