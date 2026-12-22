package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TwistPlanTest {

    private fun plan(on: Boolean = true, safe: Boolean = false, gyro: Boolean = true, screen: Boolean = true, voice: Boolean = false) =
        TwistPlan.decide(on, safe, gyro, screen, voice)

    @Test fun onWithScreenOnReadsAndStaysAlive() {
        assertEquals(TwistPlan(keepAlive = true, readSensor = true), plan())
    }

    /** Build 49 bug: nothing kept the app running, so readings stopped after the first use. */
    @Test fun staysAliveWithTheScreenOffButStopsReading() {
        val p = plan(screen = false)
        assertTrue(p.keepAlive)
        assertFalse(p.readSensor)
    }

    @Test fun pausesReadingWhileTheVoiceScreenIsUpButStaysAlive() {
        val p = plan(voice = true)
        assertTrue(p.keepAlive)
        assertFalse(p.readSensor)
        // And reads again as soon as it closes.
        assertTrue(plan(voice = false).readSensor)
    }

    @Test fun offSafeModeOrNoGyroStopsEverything() {
        assertEquals(TwistPlan(false, false), plan(on = false))
        assertEquals(TwistPlan(false, false), plan(safe = true))
        assertEquals(TwistPlan(false, false), plan(gyro = false))
    }
}
