package dev.landen.env.alarms

import dev.landen.env.alarms.challenge.Arm
import dev.landen.env.alarms.challenge.MathProblems
import dev.landen.env.alarms.challenge.PushUpCounter
import dev.landen.env.alarms.challenge.ShakeCounter
import dev.landen.env.alarms.challenge.Spot
import dev.landen.env.alarms.ring.Loudness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ChallengesTest {
    @Test
    fun mathIsRightAndGetsHarder() {
        val r = Random(4)
        for (level in 0..2) repeat(300) {
            val p = MathProblems.next(level, r)
            val n = Regex("\\d+").findAll(p.question).map { it.value.toInt() }.toList()
            assertEquals(p.question, if (level == 0) n[0] + n[1] else n[0] * n[1] + n[2], p.answer)
            assertTrue(p.answer in 1..999)
        }
    }

    private fun shakes(counter: ShakeCounter, strength: Float, seconds: Float, perSecond: Float = 3f, gravity: Boolean = false): Int {
        val noise = Random(1)
        var ns = 0L
        while (ns < seconds * 1e9) {
            val a = strength * sin(2 * PI * perSecond * ns / 1e9).toFloat()
            counter.onReading(ns, a + noise.nextFloat() - 0.5f, noise.nextFloat() - 0.5f, (if (gravity) 9.81f else 0f) + noise.nextFloat() - 0.5f)
            ns += 20_000_000
        }
        return counter.count
    }

    @Test
    fun shakingCountsAndWalkingDoesnt() {
        val n = shakes(ShakeCounter(1), 24f, 10f)
        assertTrue("$n", n in 45..62) // back and forth is two
        val jumpy = ShakeCounter(1)
        for (i in 0 until 10) jumpy.onReading(i * 350_000_000L, if (i % 2 == 0) 45f else -45f, 0f, 0f)
        assertEquals("readings that miss the turn", 10, jumpy.count)
        assertEquals("walking", 0, shakes(ShakeCounter(0), 5f, 60f, 2f))
        assertEquals("a light shake isn't a hard one", 0, shakes(ShakeCounter(2), 14f, 10f))
        val g = shakes(ShakeCounter(1, gravityIncluded = true), 24f, 10f, gravity = true)
        assertTrue("$g", g in 40..62)
        assertEquals("lying on the table", 0, shakes(ShakeCounter(0, gravityIncluded = true), 0f, 30f, gravity = true))
    }

    /** An arm with its hand on the floor and the elbow bent this much, 100 long, seen from the side. */
    private fun plantedArm(bend: Float, sure: Float = 0.95f, dx: Float = 0f): Arm {
        val wrist = Spot(200f + dx, 400f)
        val half = Math.toRadians(bend / 2.0)
        // Shoulder right above the wrist; the elbow goes back.
        val height = 2 * 50f * sin(half).toFloat()
        val back = 50f * cos(half).toFloat()
        return Arm(Spot(200f + dx, 400f - height), Spot(200f + dx + back, 400f - height / 2), wrist, sure)
    }

    private fun bendAt(t: Float, every: Float, deep: Float = 80f) = 172f - (172f - deep) * ((1 - cos(2 * PI * t / every)) / 2).toFloat()

    @Test
    fun pushUpsCountFromTheSideWithOneArmHidden() {
        val c = PushUpCounter()
        var t = 0L
        while (t < 20_000) { c.onArms(t, plantedArm(bendAt(t / 1000f, 2f)), plantedArm(90f, sure = 0.2f)); t += 60 }
        assertTrue("${c.count}", c.count in 9..10)
    }

    @Test
    fun halfwayDownDoesntCountAndNeitherDoesStandingStill() {
        val c = PushUpCounter()
        var t = 0L
        while (t < 20_000) { c.onArms(t, plantedArm(bendAt(t / 1000f, 2f, deep = 140f)), null); t += 60 }
        assertEquals(0, c.count)
        while (t < 40_000) { c.onArms(t, plantedArm(170f), null); t += 60 }
        assertEquals(0, c.count)
    }

    @Test
    fun wavingOrCurlingYourArmsDoesntCount() {
        val c = PushUpCounter()
        var t = 0L
        while (t < 20_000) {
            // Shoulder and elbow stay, the hand comes up to the shoulder and goes back down.
            val a = Math.toRadians((180 - bendAt(t / 1000f, 2f, deep = 30f)).toDouble())
            val arm = Arm(Spot(200f, 300f), Spot(200f, 350f), Spot(200f + 50f * sin(a).toFloat(), 350f + 50f * cos(a).toFloat()), 0.95f)
            c.onArms(t, arm, arm)
            t += 60
        }
        assertEquals(0, c.count)
    }

    /**
     * Arms a body tracker saw in real clips from Wikimedia Commons, 12 pictures a second: a man seen from the side
     * (5 push-ups), a trainer filmed from the front with a camera that walks around and zooms (6, and some half
     * ones that don't count), and the same trainer standing, walking and kneeling down (none).
     */
    @Test
    fun realPushUpsCountAndNothingElse() {
        fun arm(s: String) = if (s == "-") null else s.split(',').map { it.toFloat() }.let { Arm(Spot(it[0], it[1]), Spot(it[2], it[3]), Spot(it[4], it[5]), it[6]) }
        fun counted(clip: String, every: Int = 1): Int {
            val c = PushUpCounter()
            javaClass.getResourceAsStream("/pushups/$clip.txt")!!.bufferedReader().readLines().filterIndexed { i, _ -> i % every == 0 }.forEach { l ->
                val p = l.split(' ')
                c.onArms(p[1].toLong() % 100_000_000 + 100_000, arm(p[4]), arm(p[5]))
            }
            return c.count
        }
        assertEquals(5, counted("side"))
        assertEquals(6, counted("front-and-around"))
        assertEquals(0, counted("standing-and-kneeling"))
        // What the app itself saw on a test phone that needs 2 seconds for each picture, the side clip ten times slower.
        assertEquals(7, counted("slow-phone"))
        // A slow phone, or a dark room: 4 pictures a second.
        assertTrue(counted("side", 3) >= 4)
        assertTrue(counted("front-and-around", 3) >= 5)
        assertEquals(0, counted("standing-and-kneeling", 3))
    }

    @Test
    fun nobodyInThePictureIsSaid() {
        val c = PushUpCounter()
        for (t in 0L..3_000L step 100) c.onArms(t, null, null)
        assertEquals(PushUpCounter.Hint.NoBody, c.hint)
        // Losing you for a moment at the bottom doesn't lose the push-up.
        val d = PushUpCounter()
        var t = 0L
        while (t < 10_000) { val b = bendAt(t / 1000f, 2f); if (b > 95) d.onArms(t, plantedArm(b), null) else d.onArms(t, null, null); t += 60 }
        assertTrue("${d.count}", d.count >= 4)
    }

    @Test
    fun itStartsQuietAndEndsLoud() {
        assertEquals(1f, Loudness.at(0f, 0), 0f)
        assertEquals(1f, Loudness.at(30f, 30), 0f)
        assertTrue(Loudness.at(0f, 30) in 0.03f..0.1f)
        assertTrue((0..29).all { Loudness.at(it.toFloat(), 30) < Loudness.at(it + 1f, 30) })
    }
}
