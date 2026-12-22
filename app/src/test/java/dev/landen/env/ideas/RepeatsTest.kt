package dev.landen.env.ideas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RepeatsTest {
    private val zone = ZoneId.of(CalendarRules.ZONE)
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()

    @Test
    fun bibleStudyInWinterBreakStartsWhenSpringClassesDo() {
        // "Every Thursday at 7" read on Mon Dec 14, 2026: the next Thursday is in winter break.
        val r = Repeats.rule(at(2026, 12, 17, 19), Repeats.DEFAULT_TERMS)!!
        assertEquals("Spring 2027", r.termName)
        assertEquals(LocalDateTime.of(2027, 1, 14, 19, 0), local(r.firstStart))
        // Spring break week (Thu Mar 18) is skipped.
        assertEquals(listOf(LocalDateTime.of(2027, 3, 18, 19, 0)), r.skipped.map(::local))
        assertEquals("FREQ=WEEKLY;UNTIL=20270502T045959Z", r.rrule())
        assertEquals("20270319T000000Z", r.exdate())
        assertEquals("Weekly until Sat May 1, skipping 1 break day", r.describe())
    }

    @Test
    fun aMondayClassSkipsMlkDayAndSpringBreak() {
        val r = Repeats.rule(at(2027, 1, 11, 9, 30), Repeats.DEFAULT_TERMS)!!
        assertEquals(LocalDateTime.of(2027, 1, 11, 9, 30), local(r.firstStart))
        assertEquals(listOf(LocalDate.of(2027, 1, 18), LocalDate.of(2027, 3, 15)), r.skipped.map { local(it).toLocalDate() })
    }

    @Test
    fun noTermAheadMeansAddItOnce() {
        assertNull(Repeats.rule(at(2027, 6, 3, 19), Repeats.DEFAULT_TERMS))
    }

    @Test
    fun termsRoundTripAndBrokenLinesAreSkipped() {
        assertEquals(Repeats.DEFAULT_TERMS, Repeats.decode(Repeats.encode(Repeats.DEFAULT_TERMS)))
        assertEquals(Repeats.DEFAULT_TERMS, Repeats.decode(""))
        val mixed = Repeats.decode("Fall 2027 | 2027-08-23 | 2027-12-11 | 2027-09-06, 2027-11-24..2027-11-28\nnonsense\nBad | 2027-05-01 | 2026-01-01 |")
        assertEquals(1, mixed.size)
        assertEquals(2, mixed[0].breaks.size)
        assertTrue(mixed[0].isBreak(LocalDate.of(2027, 11, 26)))
    }
}
