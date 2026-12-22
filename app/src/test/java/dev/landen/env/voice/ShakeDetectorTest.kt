package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Made-up motion from a simple arm: the phone sits at the end of a forearm (or a wrist) that turns
 * from one angle to another the way arms do, slow-fast-slow. The movement and gyroscope readings
 * both come from that, 50 a second like the phone's.
 */
class ShakeDetectorTest {

    /** Turn by [angle] radians over [ms]; 0 = hold still. */
    private data class Move(val angle: Double, val ms: Int)
    private class Reading(val move: FloatArray, val turn: FloatArray)

    private enum class Hold { ScreenUp, EdgeDown, Twist }

    private val stepMs = 20

    private fun arm(vararg moves: Move, hold: Hold = Hold.ScreenUp, reach: Double = 0.35, spill: Double = 0.0, noise: Double = 0.6, seed: Int = 3): List<Reading> {
        val r = Random(seed)
        fun n() = (r.nextDouble() - 0.5) * 2 * noise
        val out = ArrayList<Reading>()
        for (m in moves) {
            val steps = m.ms / stepMs
            val t = m.ms / 1000.0
            for (i in 0 until steps) {
                val s = (i + 0.5) / steps
                val speed = m.angle / t * (30 * s * s - 60 * s * s * s + 30 * s * s * s * s)
                val push = m.angle / (t * t) * (60 * s - 180 * s * s + 120 * s * s * s)
                val along = push * reach          // the way it swings
                val pull = -speed * speed * reach // toward the elbow
                out += when (hold) {
                    Hold.ScreenUp -> Reading(f(n(), pull + n(), along + n()), f(speed, speed * spill, 0.0))
                    Hold.EdgeDown -> Reading(f(along + n(), pull + n(), n()), f(0.0, speed * spill, speed))
                    Hold.Twist -> Reading(f(pull + n(), n(), along + n()), f(speed * spill, speed, 0.0))
                }
            }
        }
        return out
    }

    private fun f(x: Double, y: Double, z: Double) = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat())

    private fun shakes(readings: List<Reading>, s: ShakeDetector.Sensitivity = ShakeDetector.Sensitivity.Medium): Int {
        val d = ShakeDetector(s)
        var hits = 0
        readings.forEachIndexed { i, r ->
            val t = i * stepMs * 1_000_000L
            d.onTurn(t, r.turn[0], r.turn[1], r.turn[2])
            if (d.onMove(t, r.move[0], r.move[1], r.move[2])) hits++
        }
        return hits
    }

    private fun twists(readings: List<Reading>, s: TwistDetector.Sensitivity): Int {
        val d = TwistDetector(s)
        var hits = 0
        readings.forEachIndexed { i, r -> if (d.onReading(i * stepMs * 1_000_000L, r.turn[0], r.turn[1], r.turn[2])) hits++ }
        return hits
    }

    private val still = Move(0.0, 600)
    private fun chops(n: Int, angle: Double = 0.9, down: Int = 180, up: Int = 200, pause: Int = 0): Array<Move> =
        (0 until n).flatMap { listOf(Move(angle, down), Move(-angle, up)) + if (pause > 0) listOf(Move(0.0, pause)) else emptyList() }.toTypedArray()

    @Test fun twoChopsOpenIt() {
        for (hold in listOf(Hold.ScreenUp, Hold.EdgeDown)) assertEquals("$hold", 1, shakes(arm(still, *chops(2), still, hold = hold)))
    }

    @Test fun differentSpeedsAndSizesWork() {
        for ((angle, down, up) in listOf(Triple(0.6, 160, 180), Triple(1.2, 220, 240), Triple(0.8, 140, 160), Triple(1.0, 200, 260))) {
            assertEquals("$angle rad in $down ms", 1, shakes(arm(still, *chops(2, angle, down, up), still)))
        }
    }

    @Test fun aShortPauseBetweenChopsIsFine() {
        assertEquals(1, shakes(arm(still, *chops(2, pause = 120), still)))
    }

    @Test fun oneChopDoesNothing() {
        assertEquals(0, shakes(arm(still, *chops(1), still)))
        assertEquals(0, shakes(arm(still, *chops(1, angle = 1.3, down = 140, up = 160), still)))
    }

    @Test fun twoChopsFarApartDoNothing() {
        assertEquals(0, shakes(arm(still, *chops(1), Move(0.0, 1200), *chops(1), still)))
    }

    /** The other gesture: two hard wrist twists, even with a clumsy grip that swings the phone a bit. */
    @Test fun aDoubleTwistNeverCountsAsAShake() {
        for (spill in listOf(0.0, 0.3, 0.6)) for (reach in listOf(0.03, 0.06, 0.1)) for (ms in listOf(100, 140, 180)) {
            val m = arm(still, Move(1.3, ms), Move(-1.3, ms), Move(1.3, ms), Move(-1.3, ms), still, hold = Hold.Twist, reach = reach, spill = spill)
            for (s in ShakeDetector.Sensitivity.entries) assertEquals("spill $spill reach $reach ms $ms $s", 0, shakes(m, s))
        }
    }

    /** And a double chop never opens the app launcher, even at the lightest twist setting. */
    @Test fun aDoubleChopNeverCountsAsATwist() {
        for (hold in listOf(Hold.ScreenUp, Hold.EdgeDown)) for (spill in listOf(0.0, 0.4, 0.8)) {
            val m = arm(still, *chops(2, angle = 1.2, down = 150, up = 170), still, hold = hold, spill = spill)
            for (s in TwistDetector.Sensitivity.entries) assertEquals("$hold spill $spill $s", 0, twists(m, s))
            assertEquals("$hold spill $spill", 1, shakes(m))
        }
    }

    @Test fun walkingAndRunningDoNothing() {
        fun steps(size: Double, turn: Double, perSecond: Double): List<Reading> = (0 until 500).map { i ->
            val a = 2 * PI * perSecond * i * stepMs / 1000
            Reading(f(size * 0.2 * sin(a * 0.5), size * sin(a), size * 0.3 * sin(a + 1)), f(turn * sin(a * 0.5), turn * 0.4 * sin(a * 0.5), 0.3))
        }
        for (s in ShakeDetector.Sensitivity.entries) {
            assertEquals("walking $s", 0, shakes(steps(4.0, 1.5, 2.0), s))
            // Running with it in your hand: hard steps, but the phone hardly turns.
            assertEquals("running $s", 0, shakes(steps(17.0, 2.4, 2.7), s))
        }
    }

    @Test fun droppingItOnTheTableDoesNothing() {
        val out = ArrayList(arm(still))
        // A hard hit that rings, then nothing.
        for (v in listOf(45.0, -38.0, 30.0, -24.0, 18.0, -10.0, 5.0)) out += Reading(f(2.0, 1.0, v), f(3.5, 0.5, 1.0))
        out += arm(still)
        for (s in ShakeDetector.Sensitivity.entries) assertEquals("$s", 0, shakes(out, s))
    }

    @Test fun pickingItUpAndTurningItOverDoesNothing() {
        assertEquals(0, shakes(arm(still, Move(1.4, 500), Move(0.0, 200), Move(-1.0, 450), Move(0.8, 400), Move(-0.6, 380), still)))
    }

    @Test fun shakingOnAndOnOpensItOnce() {
        assertEquals(1, shakes(arm(still, *chops(8), still)))
    }

    @Test fun worksEveryTimeNotJustOnce() {
        val rounds = (0 until 6).flatMap { listOf(*chops(2), Move(0.0, 3000)) }.toTypedArray()
        assertEquals(6, shakes(arm(still, *rounds)))
    }

    @Test fun sensitivityChangesHowHardYouShake() {
        val gentle = arm(still, *chops(2, angle = 0.7, down = 260, up = 280), still)
        assertEquals(0, shakes(gentle, ShakeDetector.Sensitivity.Low))
        assertEquals(1, shakes(gentle, ShakeDetector.Sensitivity.High))
        val hard = arm(still, *chops(2, angle = 1.1, down = 170, up = 190), still)
        for (s in ShakeDetector.Sensitivity.entries) assertEquals("$s", 1, shakes(hard, s))
        assertTrue(ShakeDetector.Sensitivity.of(9) == ShakeDetector.Sensitivity.Medium)
    }
}
