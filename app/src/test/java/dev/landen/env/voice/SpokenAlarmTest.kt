package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class SpokenAlarmTest {
    /** Tuesday at 10 PM. */
    private val now = ZonedDateTime.of(2026, 12, 29, 22, 0, 0, 0, ZoneId.of("America/Denver"))
    private fun read(s: String, at: ZonedDateTime = now) = SpokenAlarm.read(CommandRules.tidy(s), at)
    private fun day(d: Int, m: Int = 12, y: Int = 2026) = LocalDate.of(y, m, d).toEpochDay()

    private fun check(s: String, hour: Int, minute: Int = 0, days: Set<Int> = emptySet(), day: Long? = null, label: String = "", at: ZonedDateTime = now) =
        assertEquals(s, SpokenAlarm.Wish(hour, minute, days, day, label), read(s, at))

    @Test
    fun thePlainWays() {
        check("wake me up at 7", 7)
        check("wake me at 6:30", 6, 30)
        check("wake me up at 7:15 a.m.", 7, 15)
        check("set an alarm for 7", 7)
        check("set an alarm for 8:45 AM", 8, 45)
        check("set a 6 am alarm", 6)
        check("alarm at 7 30", 7, 30)
        check("set an alarm for seven thirty", 7, 30)
        check("wake me up at half past six", 6, 30)
        check("set an alarm for 730 am", 7, 30)
        check("can you set an alarm for noon please", 12)
        check("set alarm 9 p.m.", 21)
        check("set an alarm for 5 in the morning", 5)
        check("set an alarm for 5 in the afternoon", 17, at = now.withHour(9))
        check("set my alarm for 19:20", 19, 20)
    }

    @Test
    fun aBareTimeIsWhicheverComesFirst() {
        check("set an alarm for 5", 17, at = now.withHour(14))
        check("set an alarm for 5", 5)
        check("wake me up at 5", 5, at = now.withHour(14))
    }

    @Test
    fun days() {
        check("wake me up at 7 tomorrow", 7, day = day(30))
        check("set an alarm for tomorrow at 11 am", 11, day = day(30), at = now.withHour(10))
        check("wake me up tomorrow at 7", 7, day = null, at = now.withHour(1)) // up late: the 7 that's coming
        check("wake me up at 6 every day", 6, days = (1..7).toSet())
        check("set an alarm for 6:45 on weekdays", 6, 45, days = (1..5).toSet())
        check("wake me up at 9 on weekends", 9, days = setOf(6, 7))
        check("wake me up at 8 every monday and wednesday", 8, days = setOf(1, 3))
        check("set an alarm for 8 am on Saturday", 8, day = day(2, 1, 2027))
        check("wake me up on Thursday at 5:30", 5, 30, day = day(31))
    }

    @Test
    fun namesAndHowLong() {
        check("set an alarm for 7 called gym", 7, label = "Gym")
        check("set an alarm for 6 am for the airport", 6, label = "Airport")
        check("wake me up in 20 minutes", 22, 20, day = day(29))
        check("set an alarm in 8 hours", 6, day = day(30))
    }

    @Test
    fun otherThingsStayWhatTheyWere() {
        for (s in listOf("buy an alarm clock", "add alarm clock to my list", "remind me to set an alarm", "check the smoke alarm", "wake me up", "set an alarm", "turn off my alarm")) assertNull(s, read(s))
        fun rules(s: String) = CommandBrain.rules(listOf(s), emptyList(), now).outcome
        assertTrue(rules("add milk to my list") is Outcome.AddTodo)
        assertTrue(rules("set a timer for 5 minutes") is Outcome.Timer)
        assertTrue(rules("remind me to wake up at 7") is Outcome.AddTodo)
        assertTrue(rules("wake me up at 7") is Outcome.SetAlarm)
    }
}
