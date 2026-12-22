package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Made-up gyroscope motion at 50 readings a second (what the phone's sensor gives in "game" speed). */
class TwistDetectorTest {

    private data class Seg(val ms: Int, val peak: Float, val axis: Char = 'y')

    private val stepMs = 20

    /** Each segment is half a sine wave: a turn one way (positive peak) or the other (negative). */
    private fun motion(vararg segs: Seg, noise: Float = 0.3f, seed: Int = 1): List<FloatArray> {
        val r = Random(seed)
        val out = mutableListOf<FloatArray>()
        for (s in segs) {
            val n = s.ms / stepMs
            for (i in 0 until n) {
                val v = s.peak * sin(PI * (i + 0.5) / n).toFloat()
                fun nz() = (r.nextFloat() - 0.5f) * 2 * noise
                out += when (s.axis) {
                    'x' -> floatArrayOf(v + nz(), nz(), nz())
                    'z' -> floatArrayOf(nz(), nz(), v + nz())
                    else -> floatArrayOf(nz(), v + nz(), nz())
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

    private val still = Seg(400, 0f)

    @Test fun twoTwistsBackAndForthOpenIt() {
        val m = motion(still, Seg(140, 9f), Seg(140, -9f), Seg(140, 9f), Seg(140, -9f), still)
        assertEquals(1, count(m))
    }

    @Test fun twoFlicksWithASlowReturnOpenIt() {
        val m = motion(still, Seg(140, 9f), Seg(360, -2.5f), Seg(140, 9f), Seg(360, -2.5f), still)
        assertEquals(1, count(m))
    }

    @Test fun oneTwistAndBackDoesNothing() {
        assertEquals(0, count(motion(still, Seg(160, 9f), Seg(160, -9f), still)))
    }

    @Test fun oneTwistWithSlowReturnDoesNothing() {
        assertEquals(0, count(motion(still, Seg(160, 10f), Seg(500, -2f), still, Seg(500, 0.5f))))
    }

    @Test fun normalHandlingIsTooSlow() {
        // Picking the phone up and tilting it around: a few radians a second at most.
        val m = motion(still, Seg(300, 3f), Seg(300, -2.8f), Seg(300, 3.2f), Seg(300, -3f), Seg(300, 2.5f), still)
        assertEquals(0, count(m))
    }

    @Test fun walkingWithThePhoneDoesNothing() {
        val segs = (0 until 40).map { i -> Seg(260, if (i % 2 == 0) 1.6f else -1.4f) }.toTypedArray()
        assertEquals(0, count(motion(*segs, noise = 0.8f, seed = 7)))
    }

    @Test fun flippingOrSpinningTheScreenDoesNothing() {
        // Fast, but around the other axes (flipping it face down, spinning it on a table).
        val flip = motion(still, Seg(140, 9f, 'x'), Seg(140, -9f, 'x'), Seg(140, 9f, 'x'), Seg(140, -9f, 'x'), still)
        val spin = motion(still, Seg(140, 9f, 'z'), Seg(140, -9f, 'z'), Seg(140, 9f, 'z'), still)
        assertEquals(0, count(flip))
        assertEquals(0, count(spin))
    }

    @Test fun twistsTooFarApartDoNothing() {
        val m = motion(still, Seg(140, 9f), Seg(140, -9f), Seg(1200, 0f), Seg(140, 9f), Seg(140, -9f), still)
        assertEquals(0, count(m))
    }

    @Test fun sensitivityChangesHowHardYouTwist() {
        val gentle = motion(still, Seg(140, 4.6f), Seg(140, -4.6f), Seg(140, 4.6f), Seg(140, -4.6f), still)
        assertEquals(0, count(gentle, TwistDetector.Sensitivity.Low))
        assertEquals(0, count(gentle, TwistDetector.Sensitivity.Medium))
        assertEquals(1, count(gentle, TwistDetector.Sensitivity.High))
        val medium = motion(still, Seg(140, 6f), Seg(140, -6f), Seg(140, 6f), Seg(140, -6f), still)
        assertEquals(0, count(medium, TwistDetector.Sensitivity.Low))
        assertEquals(1, count(medium, TwistDetector.Sensitivity.Medium))
    }

    @Test fun keepsTwistingOpensItOnlyOnce() {
        val segs = (0 until 8).map { i -> Seg(140, if (i % 2 == 0) 9f else -9f) }.toTypedArray()
        assertEquals(1, count(motion(still, *segs, still)))
    }

    @Test fun worksAgainAfterAPause() {
        val pair = arrayOf(Seg(140, 9f), Seg(140, -9f), Seg(140, 9f), Seg(140, -9f))
        assertEquals(2, count(motion(still, *pair, Seg(2000, 0f), *pair, still)))
    }

    /** Over and over, the way you'd use it all day: every double twist counts, with gaps in between. */
    @Test fun worksEveryTimeNotJustOnce() {
        val d = TwistDetector()
        val pair = motion(still, Seg(140, 9f), Seg(140, -9f), Seg(140, 9f), Seg(140, -9f), still)
        var t = 0L
        var hits = 0
        repeat(10) { round ->
            // The sensor stops and starts again between uses (screen off, voice screen up), so
            // timestamps jump ahead; the detector is reset like the watcher does.
            t += (5_000L + round * 37_000L) * 1_000_000L
            d.reset()
            pair.forEach { v -> if (d.onReading(t, v[0], v[1], v[2])) hits++; t += stepMs * 1_000_000L }
        }
        assertEquals(10, hits)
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
