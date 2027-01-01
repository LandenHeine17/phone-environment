package dev.landen.env.alarms

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** When alarms ring, and what's left of them after a restart, a new time zone or two at once. */
class AlarmBookTest {
    private val denver = ZoneId.of("America/Denver")
    private val chicago = ZoneId.of("America/Chicago")
    private fun at(text: String, zone: ZoneId = denver) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private fun say(ms: Long?, zone: ZoneId = denver) = ms?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() }
    private val min = 60_000L

    // Tuesday, December 29.
    private val night = at("2026-12-29T23:00")
    private val seven = Alarm(1, 7, 0)
    private val weekdays = Alarm(2, 7, 0, days = setOf(1, 2, 3, 4, 5))

    @Test
    fun aOneTimeAlarmRingsTheNextTimeItsThatTimeAndThenIsOff() {
        var b = AlarmBook().save(seven, night, denver)
        assertEquals("2026-12-30T07:00", say(b.next()!!.second))
        assertEquals("8 h", AlarmTimes.until(night, b.next()!!.second))
        val then = at("2026-12-30T07:00")
        b = b.due(1, then, denver)
        assertEquals(listOf(1), b.ringing.map { it.id })
        assertFalse(b.alarm(1)!!.on)
        b = b.done(1, then + min)
        assertTrue(b.ringing.isEmpty())
        assertNull(b.next())
        assertEquals("switched on again, it's tomorrow's", "2026-12-31T07:00", say(b.turn(1, true, then + 5 * min, denver).next()!!.second))
    }

    @Test
    fun aRepeatingAlarmGoesOnToItsNextDay() {
        // Thursday, then the weekend, then Monday.
        var b = AlarmBook().save(weekdays, at("2026-12-31T06:00"), denver)
        b = b.due(2, at("2026-12-31T07:00"), denver).done(2, at("2026-12-31T07:01"))
        assertEquals("2027-01-01T07:00", say(b.next()!!.second))
        b = b.due(2, at("2027-01-01T07:00"), denver).done(2, at("2027-01-01T07:01"))
        assertEquals("2027-01-04T07:00", say(b.next()!!.second))
        assertTrue(b.alarm(2)!!.on)
    }

    @Test
    fun skippingLeavesOutOnlyTheNextOne() {
        var b = AlarmBook().save(weekdays, night, denver).skipNext(2, night, denver)
        assertEquals("2026-12-31T07:00", say(b.next()!!.second))
        assertEquals("and back", "2026-12-30T07:00", say(b.skipNext(2, night, denver).next()!!.second))
        b = b.due(2, at("2026-12-31T07:00"), denver).done(2, at("2026-12-31T07:01"))
        assertEquals(0L, b.alarm(2)!!.skipDay)
        // Once a week and skipped: the week after.
        val weekly = AlarmBook().save(Alarm(3, 7, 0, days = setOf(3)), night, denver).skipNext(3, night, denver)
        assertEquals("2027-01-06T07:00", say(weekly.next()!!.second))
    }

    @Test
    fun snoozeComesBackAsOftenAsYouSaid() {
        var b = AlarmBook().save(seven.copy(snooze = 5, snoozes = 2), night, denver)
        var t = at("2026-12-30T07:00")
        b = b.due(1, t, denver)
        repeat(2) {
            assertTrue(b.canSnooze(b.ringing.single()))
            b = b.snooze(1, t)
            assertTrue(b.ringing.isEmpty())
            t += 5 * min
            assertEquals(t, b.next()!!.second)
            b = b.napOver(1, t, denver)
        }
        assertFalse("used up", b.canSnooze(b.ringing.single()))
        assertEquals(b, b.snooze(1, t))
        assertNull(b.done(1, t).next())
    }

    @Test
    fun turningOffASnoozedAlarmEndsTheSnooze() {
        val t = at("2026-12-30T07:00")
        val b = AlarmBook().save(weekdays, night, denver).due(2, t, denver).snooze(2, t).done(2, t + min)
        assertTrue(b.naps.isEmpty())
        assertEquals("2026-12-31T07:00", say(b.next()!!.second))
    }

    @Test
    fun twoAtOnceWaitInLine() {
        val t = at("2026-12-30T07:00")
        var b = AlarmBook().save(seven, night, denver).save(Alarm(4, 7, 1), night, denver)
        b = b.due(1, t, denver).due(4, t + min, denver)
        assertEquals(listOf(1, 4), b.ringing.map { it.id })
        b = b.done(1, t + 3 * min)
        assertEquals(listOf(4), b.ringing.map { it.id })
        assertEquals("the second one gets its full time", t + 3 * min, b.ringing.single().since)
        // One that's due while another is snoozed, and the snooze ending while that rings.
        b = AlarmBook().save(seven, night, denver).save(Alarm(4, 7, 3), night, denver).due(1, t, denver).snooze(1, t).due(4, t + 3 * min, denver).napOver(1, t + 5 * min, denver)
        assertEquals(listOf(4, 1), b.ringing.map { it.id })
    }

    @Test
    fun aRestartCarriesOn() {
        val t = at("2026-12-30T07:00")
        // It was ringing when the phone went off.
        var b = again(AlarmBook().save(weekdays, night, denver).due(2, t, denver)).plan(t + 2 * min, denver)
        assertEquals(listOf(2), b.ringing.map { it.id })
        // Off from 6:50 to 7:10: it rings when the phone is back.
        b = again(AlarmBook().save(weekdays, night, denver)).plan(t + 10 * min, denver)
        assertEquals(listOf(2), b.ringing.map { it.id })
        assertEquals(t, b.ringing.single().due)
        assertEquals("2026-12-31T07:00", say(b.next()!!.second))
        // Back at noon: it says so instead.
        b = again(AlarmBook().save(weekdays, night, denver)).plan(at("2026-12-30T12:00"), denver)
        assertTrue(b.ringing.isEmpty())
        assertEquals(listOf(Missed(2, t, rang = false)), b.missed)
        assertEquals("2026-12-31T07:00", say(b.next()!!.second))
        // A one-time alarm missed that way is off, not on for the day after.
        b = again(AlarmBook().save(seven, night, denver)).plan(at("2026-12-30T12:00"), denver)
        assertFalse(b.alarm(1)!!.on)
        // Snoozed when it went off.
        b = again(AlarmBook().save(seven, night, denver).due(1, t, denver).snooze(1, t)).plan(t + 9 * min, denver)
        assertEquals(listOf(1), b.ringing.map { it.id })
        assertEquals(1, b.ringing.single().snoozes)
    }

    @Test
    fun aPhoneThatStartsUpIn1970DoesntLoseOrInventAlarms() {
        val b = AlarmBook().save(weekdays, night, denver).save(seven, night, denver)
        val confused = again(b).plan(5_000, denver)
        assertTrue(confused.ringing.isEmpty())
        val right = confused.plan(at("2026-12-30T06:50"), denver)
        assertTrue(right.ringing.isEmpty())
        assertTrue(right.missed.isEmpty())
        assertEquals(setOf("2026-12-30T07:00"), right.armed.values.map { say(it.at) }.toSet())
        assertEquals(2, right.armed.size)
    }

    @Test
    fun anotherTimeZoneKeepsTheClockTimeAndNeverDropsOne() {
        val b = AlarmBook().save(weekdays, night, denver).save(seven, night, denver)
        // Landing in Chicago at night: 7 there.
        for (o in b.plan(night, chicago).armed.values) assertEquals("2026-12-30T07:00", say(o.at, chicago))
        // The clock jumps from 6:30 to 7:30: it hasn't rung, so it rings when it was going to.
        val jumped = b.plan(at("2026-12-30T06:30"), chicago)
        for (o in jumped.armed.values) assertEquals("2026-12-30T07:00", say(o.at))
        // A phone at the edge of two zones flips back: still 7 at home.
        for (o in jumped.plan(at("2026-12-30T06:35"), denver).armed.values) assertEquals("2026-12-30T07:00", say(o.at))
        // It rang in Chicago; flying west, the same 7 comes by again. Once is enough.
        val rang = AlarmBook().save(weekdays, night, chicago).due(2, at("2026-12-30T07:00", chicago), chicago).done(2, at("2026-12-30T07:01", chicago))
        assertEquals("2026-12-31T07:00", say(rang.plan(at("2026-12-30T06:30"), denver).next()!!.second))
    }

    @Test
    fun daylightSaving() {
        val daily = Alarm(5, 2, 30, days = (1..7).toSet())
        // March 14, 2027: 2:30 doesn't exist. It rings as the clock goes to 3.
        assertEquals("2027-03-14T03:00", say(AlarmTimes.next(daily, at("2027-03-13T20:00"), denver)!!.at))
        // November 7, 2027: 1:30 comes twice. It rings the first time, and not again an hour later.
        val twice = daily.copy(hour = 1)
        val first = AlarmTimes.next(twice, at("2027-11-06T20:00"), denver)!!
        assertEquals("2027-11-07T01:30", say(first.at))
        val b = AlarmBook().save(twice, at("2027-11-06T20:00"), denver).due(5, first.at, denver).done(5, first.at + min)
        assertEquals("2027-11-08T01:30", say(b.next()!!.second))
        // The morning after the change it's still 7 on the clock.
        assertEquals("2027-03-14T07:00", say(AlarmTimes.next(weekdays.copy(days = setOf(7)), at("2027-03-13T20:00"), denver)!!.at))
    }

    @Test
    fun nobodyThereRestsAndRingsAgainAndGivesUpInTheEnd() {
        var t = at("2026-12-30T07:00")
        var b = AlarmBook().save(weekdays.copy(snooze = 0), night, denver).due(2, t, denver)
        repeat(AlarmBook.ROUNDS - 1) {
            t += AlarmBook.ROUND
            b = b.nobodyThere(2, t)
            assertTrue(b.ringing.isEmpty())
            t += AlarmBook.REST
            b = b.napOver(2, t, denver)
            assertEquals(1, b.ringing.size)
        }
        b = b.nobodyThere(2, t + AlarmBook.ROUND)
        assertTrue(b.ringing.isEmpty() && b.naps.isEmpty())
        assertTrue(b.missed.single().rang)
        assertEquals("2026-12-31T07:00", say(b.next()!!.second))
    }

    @Test
    fun ringItNowChangesNothingElse() {
        val b = AlarmBook().save(weekdays, night, denver)
        val tried = b.test(2, night)
        assertTrue(tried.ringing.single().test)
        assertEquals(b, tried.done(2, night + min))
        val off = AlarmBook().save(seven.copy(on = false), night, denver)
        assertEquals(off, off.test(1, night).done(1, night + min))
    }

    @Test
    fun lateIsBetterThanNever() {
        val b = AlarmBook().save(seven, night, denver).due(1, at("2026-12-30T09:30"), denver)
        assertEquals(1, b.ringing.size)
        // Android asking for one that's no longer set does nothing.
        assertTrue(AlarmBook().save(seven, night, denver).turn(1, false, night, denver).due(1, at("2026-12-30T07:00"), denver).ringing.isEmpty())
    }

    @Test
    fun aNamedDayIsKeptForOneTimeAlarms() {
        val saturday = java.time.LocalDate.of(2027, 1, 2).toEpochDay()
        val b = AlarmBook().save(seven, night, denver, day = saturday)
        assertEquals("2027-01-02T07:00", say(b.next()!!.second))
        assertEquals("Sat, Jan 2", AlarmTimes.days(b.alarm(1)!!, night, denver))
    }

    private fun again(b: AlarmBook) = AlarmBook.fromJson(JSONObject(b.toJson().toString())).also { assertEquals(b, it) }

    @Test
    fun everythingIsStillThereAfterSaving() {
        val a = Alarm(
            9, 6, 45, setOf(2, 4), "Lab", sound = Sounds.OWN + "s1", soundName = "Song", volume = 60, ramp = 0, vibrate = false, snooze = 10, snoozes = 0,
            challenges = listOf(Challenge(Challenge.Kind.PushUps, count = 15), Challenge(Challenge.Kind.Scan, code = 1), Challenge(Challenge.Kind.Math, 2, 5)),
        )
        val b = AlarmBook(codes = listOf(SavedCode(1, "Shampoo", SavedCode.print("0123")))).save(a, night, denver)
        again(b.due(9, b.next()!!.second, denver).snooze(9, b.next()!!.second))
        // One that can't be read doesn't take the others with it.
        val broken = b.toJson().apply { getJSONArray("alarms").put(JSONObject().put("id", 3).put("hour", 99)) }
        assertEquals(b, AlarmBook.fromJson(broken))
    }

    @Test
    fun aBackupAddsWhatYouDontHave() {
        val old = AlarmBook(codes = listOf(SavedCode(4, "Shampoo", SavedCode.print("0123")))).save(seven, night, denver)
            .save(Alarm(2, 8, 0, challenges = listOf(Challenge(Challenge.Kind.Scan, code = 4))), night, denver)
        val here = AlarmBook(codes = listOf(SavedCode(1, "Cereal", SavedCode.print("999")))).save(Alarm(1, 7, 0), night, denver)
        val both = here.restore(old.alarms, old.codes, night, denver)
        assertEquals(2, both.alarms.size)
        val code = both.alarms.last().challenges.single().code
        assertEquals("Shampoo", both.codes.single { it.id == code }.name)
        assertEquals("twice changes nothing", both, both.restore(old.alarms, old.codes, night, denver))
    }

    @Test
    fun theSameCodeReadsTheSameAndIsntKeptItself() {
        assertEquals(SavedCode.print("036000291452"), SavedCode.print("0036000291452"))
        assertFalse(SavedCode.print("WIFI:S:home;P:secret;;").contains("secret"))
        assertTrue(SavedCode.print("a") != SavedCode.print("b"))
    }

    @Test
    fun itCountsHowRingingWent() {
        val hard = Alarm(1, 7, 0, days = setOf(1, 2, 3, 4, 5, 6, 7), challenges = listOf(Challenge(Challenge.Kind.Math)))
        val first = at("2026-12-30T07:00")
        var b = AlarmBook().save(hard, night, denver).test(1, night).done(1, night + 1)
        assertEquals("trying it out isn't ringing", AlarmTally(), b.tally)
        b = b.due(1, first + 1_500, denver).snooze(1, first + min).napOver(1, first + 6 * min, denver).done(1, first + 7 * min)
        assertEquals(AlarmTally(rang = 1, off = 1, challenges = 1, snoozed = 1, lastRang = first + 1_500, lastLate = 1_500, mostLate = 1_500), b.tally)
        // The phone was off the next morning until noon, and on Friday nobody was there for any round.
        b = b.plan(at("2026-12-31T12:00"), denver)
        assertEquals(1, b.tally.missed)
        var t = at("2027-01-01T07:00")
        b = b.due(1, t, denver)
        repeat(AlarmBook.ROUNDS) { t += AlarmBook.ROUND; b = b.nobodyThere(1, t); t += AlarmBook.REST; b = b.napOver(1, t, denver) }
        assertEquals("one alarm, however many rounds", AlarmTally(rang = 2, off = 1, challenges = 1, snoozed = 1, missed = 2, lastRang = at("2027-01-01T07:00"), lastLate = 0, mostLate = 1_500), b.tally)
        b = b.cutOff(t)
        assertEquals("ended in the middle of ringing", 1 to t, b.tally.cutOff to b.tally.lastCutOff)
        assertEquals("kept with the rest", b.tally, AlarmBook.fromJson(JSONObject(b.toJson().toString())).tally)
        assertEquals("alarms from before it counted", AlarmTally(), AlarmBook.fromJson(JSONObject("{\"version\":1,\"alarms\":[]}")).tally)
    }

    @Test
    fun words() {
        assertEquals("7 h 12 min", AlarmTimes.until(0, (7 * 60 + 12) * min))
        assertEquals("1 min", AlarmTimes.until(0, min))
        assertEquals("less than a minute", AlarmTimes.until(0, 20_000))
        assertEquals("2 days 3 h", AlarmTimes.until(0, (51 * 60) * min))
        assertEquals("Weekdays", AlarmTimes.days(weekdays, night, denver))
        assertEquals("Mon, Wed", AlarmTimes.days(seven.copy(days = setOf(3, 1)), night, denver))
        assertEquals("7:05 AM", AlarmTimes.clock(7, 5, h24 = false))
        assertEquals("19:05", AlarmTimes.clock(19, 5, h24 = true))
    }
}
