package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Made-up gyroscope motion at 50 readings a second (what the phone's sensor gives in "game" speed).
 * Each segment is half a sine wave: a turn one way (positive peak) or the other (negative).
 * A 140 ms half-wave at 9 rad/s turns the phone about 45 degrees.
 */
class TwistDetectorTest {

    private data class Seg(val ms: Int, val peak: Float, val axis: Char = 'y', val mix: Float = 0f)

    private val stepMs = 20

    private fun motion(vararg segs: Seg, noise: Float = 0.3f, seed: Int = 1): List<FloatArray> {
        val r = Random(seed)
        val out = mutableListOf<FloatArray>()
        for (s in segs) {
            val n = maxOf(1, s.ms / stepMs)
            for (i in 0 until n) {
                val v = s.peak * sin(PI * (i + 0.5) / n).toFloat()
                fun nz() = (r.nextFloat() - 0.5f) * 2 * noise
                out += when (s.axis) {
                    'x' -> floatArrayOf(v + nz(), v * s.mix + nz(), nz())
                    'z' -> floatArrayOf(nz(), v * s.mix + nz(), v + nz())
                    else -> floatArrayOf(v * s.mix + nz(), v + nz(), nz())
                }
            }
        }
        return out
    }

    private fun count(readings: List<FloatArray>, s: TwistDetector.Sensitivity = TwistDetector.Sensitivity.Medium): Int {
        val d = TwistDetector(s)
        var hits = 0
        readings.forEachIndexed { i, v -> if (d.onReading(i * stepMs * 1_000_000L, v[0], v[1], v[2])) hits++ }
        return hits
    }

    private val still = Seg(500, 0f)
    private fun doubleTwist(peak: Float = 9f, ms: Int = 140) =
        arrayOf(Seg(ms, peak), Seg(ms, -peak), Seg(ms, peak), Seg(ms, -peak))

    // --- A deliberate double twist still works ---

    @Test fun twoTwistsBackAndForthOpenIt() {
        assertEquals(1, count(motion(still, *doubleTwist(), still)))
    }

    @Test fun startingTheOtherWayWorksToo() {
        assertEquals(1, count(motion(still, *doubleTwist(-9f), still)))
    }

    @Test fun aSofterReturnAtTheEndStillCounts() {
        assertEquals(1, count(motion(still, Seg(140, 9f), Seg(140, -9f), Seg(140, 9f), Seg(180, -5f), still)))
    }

    @Test fun fasterTwistsWork() {
        assertEquals(1, count(motion(still, *doubleTwist(13f, 100), still)))
    }

    @Test fun worksEveryTimeNotJustOnce() {
        val d = TwistDetector()
        val pair = motion(still, *doubleTwist(), still)
        var t = 0L
        var hits = 0
        repeat(10) { round ->
            // The sensor stops and starts between uses (screen off, voice screen up): timestamps jump.
            t += (5_000L + round * 37_000L) * 1_000_000L
            d.reset()
            pair.forEach { v -> if (d.onReading(t, v[0], v[1], v[2])) hits++; t += stepMs * 1_000_000L }
        }
        assertEquals(10, hits)
    }

    @Test fun worksAgainAfterAPause() {
        assertEquals(2, count(motion(still, *doubleTwist(), Seg(2000, 0f), *doubleTwist(), still)))
    }

    // --- Everyday handling doesn't (what builds 49-54 let through) ---

    @Test fun outBackOutIsNotEnoughAnyMore() {
        assertEquals(0, count(motion(still, Seg(140, 9f), Seg(140, -9f), Seg(140, 9f), still)))
    }

    @Test fun twoFlicksTheSameWayDontCount() {
        assertEquals(0, count(motion(still, Seg(140, 9f), Seg(360, -2.5f), Seg(140, 9f), Seg(360, -2.5f), still)))
    }

    @Test fun oneTwistAndBackDoesNothing() {
        assertEquals(0, count(motion(still, Seg(160, 9f), Seg(160, -9f), still)))
    }

    @Test fun fidgetingOrShakingTheWholeTimeDoesNothing() {
        // Twisting back and forth over and over (fidgeting, shaking it): no stillness around it.
        val segs = (0 until 10).map { i -> Seg(140, if (i % 2 == 0) 9f else -9f) }.toTypedArray()
        assertEquals(0, count(motion(still, *segs, still)))
    }

    @Test fun moreMotionRightAfterCancelsIt() {
        assertEquals(0, count(motion(still, *doubleTwist(), Seg(120, 0f), Seg(200, 7f, 'x'), still)))
    }

    @Test fun startingMidMotionDoesNothing() {
        // Already moving the phone (lifting it) when the twists happen.
        assertEquals(0, count(motion(still, Seg(400, 6f, 'x'), *doubleTwist(), still)))
    }

    @Test fun tapsBumpsAndBuzzesDoNothing() {
        // Very short sharp spikes: lots of speed, almost no actual turning.
        val taps = (0 until 8).map { i -> Seg(20, if (i % 2 == 0) 15f else -15f) }.flatMap { listOf(it, Seg(60, 0f)) }.toTypedArray()
        assertEquals(0, count(motion(still, *taps, still)))
        val jiggle = (0 until 6).map { i -> Seg(40, if (i % 2 == 0) 10f else -10f) }.toTypedArray()
        assertEquals(0, count(motion(still, *jiggle, still), TwistDetector.Sensitivity.High))
    }

    @Test fun pickingItUpAndTurningItToLookDoesNothing() {
        // A big turn, but slower, often around more than one axis.
        val m = motion(still, Seg(600, 4f, 'y', 0.6f), Seg(400, -3f), Seg(500, 3.5f, 'x'), still)
        for (s in TwistDetector.Sensitivity.entries) assertEquals(s.name, 0, count(m, s))
    }

    @Test fun pocketingItDoesNothing() {
        // A fast roll one way while sliding it in, then jostling around other axes.
        val m = motion(still, Seg(250, 8f, 'y', 0.5f), Seg(200, 7f, 'x'), Seg(150, -6f, 'z'), Seg(200, 5f, 'x'), still)
        for (s in TwistDetector.Sensitivity.entries) assertEquals(s.name, 0, count(m, s))
    }

    @Test fun walkingWithThePhoneDoesNothing() {
        // Arm swing: steady back-and-forth, slower, mostly around the phone's width.
        val swing = (0 until 30).map { i -> Seg(500, if (i % 2 == 0) 5f else -5f, 'x', 0.9f) }.toTypedArray()
        val rolling = (0 until 30).map { i -> Seg(450, if (i % 2 == 0) 6f else -6f) }.toTypedArray()
        for (s in TwistDetector.Sensitivity.entries) {
            assertEquals(s.name, 0, count(motion(*swing, noise = 0.8f, seed = 7), s))
            assertEquals(s.name, 0, count(motion(*rolling, noise = 0.8f, seed = 8), s))
        }
    }

    @Test fun flippingOrSpinningTheScreenDoesNothing() {
        val flip = motion(still, Seg(140, 9f, 'x'), Seg(140, -9f, 'x'), Seg(140, 9f, 'x'), Seg(140, -9f, 'x'), still)
        val spin = motion(still, Seg(140, 9f, 'z'), Seg(140, -9f, 'z'), Seg(140, 9f, 'z'), Seg(140, -9f, 'z'), still)
        assertEquals(0, count(flip, TwistDetector.Sensitivity.High))
        assertEquals(0, count(spin, TwistDetector.Sensitivity.High))
    }

    @Test fun halfTwistHalfTiltDoesNothing() {
        // Twisting while also tipping the phone a lot (a wave, a shrug): not mostly around the long axis.
        val m = motion(still, *doubleTwist().map { it.copy(axis = 'x', mix = 0.8f) }.toTypedArray(), still)
        assertEquals(0, count(m, TwistDetector.Sensitivity.High))
    }

    @Test fun twistsTooFarApartDoNothing() {
        val m = motion(still, Seg(140, 9f), Seg(140, -9f), Seg(700, 0f), Seg(140, 9f), Seg(140, -9f), still)
        assertEquals(0, count(m))
    }

    @Test fun aTurnThatKeepsGoingDoesNothing() {
        // Four swings but the phone ends up far from where it started (big outs, tiny backs).
        val m = motion(still, Seg(250, 10f), Seg(100, -6.6f), Seg(250, 10f), Seg(100, -5f), still)
        assertEquals(0, count(m, TwistDetector.Sensitivity.High))
    }

    // --- Settings ---

    @Test fun sensitivityChangesHowHardYouTwist() {
        val gentle = motion(still, *doubleTwist(5.6f, 220), still)
        assertEquals(0, count(gentle, TwistDetector.Sensitivity.Low))
        assertEquals(0, count(gentle, TwistDetector.Sensitivity.Medium))
        assertEquals(1, count(gentle, TwistDetector.Sensitivity.High))
        val medium = motion(still, *doubleTwist(7.4f, 160), still)
        assertEquals(0, count(medium, TwistDetector.Sensitivity.Low))
        assertEquals(1, count(medium, TwistDetector.Sensitivity.Medium))
        val firm = motion(still, *doubleTwist(10f), still)
        assertEquals(1, count(firm, TwistDetector.Sensitivity.Low))
    }

    @Test fun sensitivityFromSettingsIndex() {
        assertEquals(TwistDetector.Sensitivity.Low, TwistDetector.Sensitivity.of(0))
        assertEquals(TwistDetector.Sensitivity.Medium, TwistDetector.Sensitivity.of(1))
        assertEquals(TwistDetector.Sensitivity.High, TwistDetector.Sensitivity.of(2))
        assertEquals(TwistDetector.Sensitivity.Medium, TwistDetector.Sensitivity.of(9))
        assertTrue(TwistDetector.Sensitivity.High.threshold < TwistDetector.Sensitivity.Low.threshold)
        assertFalse(TwistDetector.Sensitivity.Medium.threshold <= 0f)
    }
}
