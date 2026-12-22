package dev.landen.env.voice

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Spots two quick wrist twists in gyroscope readings. Pure Kotlin so it can be tested with made-up
 * motion. A "swing" is a burst of fast turning around the phone's long axis (the way your wrist
 * turns it). Two patterns count as a double twist:
 *  - three swings back and forth in a row (out, back, out), or
 *  - two swings the same way with a slower return between them (flick, come back, flick).
 * One twist and back, picking the phone up, turning it over or walking don't count.
 */
class TwistDetector(sensitivity: Sensitivity = Sensitivity.Medium) {

    enum class Sensitivity(
        /** How fast a swing has to turn, in radians per second. */
        val threshold: Float,
        val label: String,
    ) {
        Low(6.5f, "Low"),
        Medium(5.0f, "Medium"),
        High(3.8f, "High");

        companion object {
            fun of(i: Int): Sensitivity = entries.getOrElse(i) { Medium }
        }
    }

    var sensitivity: Sensitivity = sensitivity
        set(value) {
            field = value
            reset()
        }

    private data class Swing(val sign: Int, val startNs: Long)

    private val swings = ArrayDeque<Swing>()
    /** The swing happening right now (0 = none). */
    private var currentSign = 0
    private var cooldownUntilNs = 0L

    fun reset() {
        swings.clear()
        currentSign = 0
    }

    /**
     * One gyroscope reading (radians per second; y is the phone's long axis).
     * Returns true once when a double twist finishes.
     */
    fun onReading(timeNs: Long, x: Float, y: Float, z: Float): Boolean {
        if (timeNs < cooldownUntilNs) return false
        val t = sensitivity.threshold
        val ay = abs(y)
        val other = hypot(x, z)
        val sign = if (y >= 0) 1 else -1

        // A swing ends when turning drops to half the threshold (so one swing never counts twice).
        if (currentSign != 0 && (ay < t * 0.5f || sign != currentSign)) currentSign = 0
        // Mostly around the long axis: turning the phone over or spinning it flat doesn't count.
        if (currentSign == 0 && ay >= t && ay >= other * DOMINANCE) {
            currentSign = sign
            swings.addLast(Swing(sign, timeNs))
            while (swings.isNotEmpty() && timeNs - swings.first().startNs > WINDOW_NS) swings.removeFirst()
            if (matches()) {
                reset()
                cooldownUntilNs = timeNs + COOLDOWN_NS
                return true
            }
        }
        return false
    }

    private fun matches(): Boolean {
        val list = swings.toList()
        val n = list.size
        if (n >= 3) {
            // Three alternating swings, each close to the one before.
            val a = list[n - 3]; val b = list[n - 2]; val c = list[n - 1]
            if (a.sign != b.sign && b.sign != c.sign &&
                b.startNs - a.startNs <= GAP_NS && c.startNs - b.startNs <= GAP_NS
            ) return true
        }
        if (n >= 2) {
            // Two flicks the same way, with a slow return in between.
            val a = list[n - 2]; val b = list[n - 1]
            val gap = b.startNs - a.startNs
            if (a.sign == b.sign && gap in SAME_MIN_NS..SAME_MAX_NS) return true
        }
        return false
    }

    companion object {
        private const val MS = 1_000_000L
        const val DOMINANCE = 1.4f
        const val GAP_NS = 500 * MS
        const val SAME_MIN_NS = 150 * MS
        const val SAME_MAX_NS = 800 * MS
        const val WINDOW_NS = 1_400 * MS
        const val COOLDOWN_NS = 1_500 * MS
    }
}
