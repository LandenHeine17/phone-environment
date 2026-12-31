package dev.landen.env.alarms

import dev.landen.env.alarms.Challenge.Kind
import dev.landen.env.alarms.ring.Hush
import dev.landen.env.alarms.ring.Loudness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Silence while you do a challenge, and the sound back when nothing happens. */
class HushTest {
    private val s = 1_000L

    @Test
    fun silentWhileYouGoOnAndBackWhenYouStop() {
        for (k in Kind.entries) {
            val h = Hush()
            assertFalse("$k: it rings until a challenge is open", h.quiet(0))
            assertNull(h.left(0))
            h.open("0 $k", k, 0)
            assertTrue(h.quiet(0))
            var t = Hush.toStart(k) - 1
            assertTrue("$k: time to start", h.quiet(t))
            repeat(200) {
                h.progress(k, t)
                t += Hush.toGoOn(k) - 1
                assertTrue("$k: still at it", h.quiet(t))
            }
            t += 2
            assertFalse("$k: nothing for a while", h.quiet(t))
            assertEquals(0L, h.left(t))
            h.progress(k, t + 90 * s)
            assertTrue("$k: going on makes it silent again", h.quiet(t + 90 * s))
        }
    }

    @Test
    fun thinkingWalkingAndGettingIntoPositionHaveTime() {
        assertTrue(Hush.toGoOn(Kind.Math) >= 45 * s)
        assertTrue(Hush.toStart(Kind.Scan) >= 90 * s)
        assertTrue(Hush.toStart(Kind.PushUps) >= 45 * s)
        assertTrue(Kind.entries.all { Hush.toStart(it) <= 120 * s && Hush.toGoOn(it) in Hush.WARN + 1..60 * s })
    }

    @Test
    fun closingItAndOpeningItAgainIsNoWayToSleepOn() {
        val h = Hush()
        h.open("0 Scan", Kind.Scan, 0)
        h.close()
        assertFalse(h.quiet(1))
        h.open("0 Scan", Kind.Scan, 10 * s)
        assertEquals("what was left of the first time", 110 * s, h.left(10 * s))
        h.close()
        h.open("0 Scan", Kind.Scan, 300 * s)
        assertEquals(Hush.AGAIN, h.left(300 * s))
        // The next one in line has its own time, and so has the next alarm.
        h.open("1 Scan", Kind.Scan, 400 * s)
        assertEquals(120 * s, h.left(400 * s))
        h.reset()
        assertFalse(h.quiet(400 * s))
        h.open("0 Scan", Kind.Scan, 500 * s)
        assertEquals(120 * s, h.left(500 * s))
    }

    @Test
    fun aTouchHelpsAndOneThatCantRunDoesntHideTheAlarm() {
        val h = Hush()
        h.touch(0)
        h.progress(Kind.Math, 0)
        assertFalse("only with a challenge open", h.quiet(0))
        h.open("0 Shake", Kind.Shake, 0)
        h.touch(100 * s)
        assertTrue(h.quiet(100 * s + Hush.TOUCH - 1))
        h.open("1 Scan", Kind.Scan, 200 * s)
        h.stuck(201 * s)
        assertEquals("the camera can't run: not two minutes of silence", Hush.TOUCH, h.left(201 * s))
        h.touch(202 * s)
        assertEquals(Hush.TOUCH, h.left(202 * s))
    }

    @Test
    fun theSoundComesBackGently() {
        assertEquals(0.2f, Loudness.back(0), 0.001f)
        assertEquals(1f, Loudness.back(Loudness.BACK_MS), 0f)
        assertEquals(1f, Loudness.back(60 * s), 0f)
    }
}
