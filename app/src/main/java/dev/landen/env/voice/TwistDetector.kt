package dev.landen.env.voice

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Spots a deliberate double wrist twist in gyroscope readings: out and back, out and back, quickly,
 * with the phone still before and after. Pure Kotlin so it can be tested with made-up motion.
 *
 * A "swing" is one fast turn around the phone's long axis (the way your wrist turns it). To count,
 * each swing has to be fast ([Sensitivity.threshold] at its peak), turn far enough (about 35°, so
 * bumps, taps and buzzes don't count), be over quickly, and be mostly around the long axis
 * (picking the phone up, flipping it or swinging your arm turn it other ways).
 *
 * The double twist is exactly four swings, each the opposite way from the one before, close
 * together, starting after a moment of stillness, ending about where the phone started, and followed
 * by a moment of stillness. The last swing (coming back to rest) may be a bit softer.
 *
 * Build 49-54 counted three swings, or two flicks the same way, and a single fast reading was a
 * swing: too easy to set off by just handling the phone. Those patterns no longer count.
 *
 * Readings arrive on the sensor thread and settings change on the main one, hence the locks.
 */
class TwistDetector(sensitivity: Sensitivity = Sensitivity.Medium) {

    enum class Sensitivity(
        /** How fast a swing has to turn at its peak, in radians per second. */
        val threshold: Float,
        val label: String,
    ) {
        Low(8.5f, "Low"),
        Medium(6.5f, "Medium"),
        High(5.0f, "High");

        companion object {
            fun of(i: Int): Sensitivity = entries.getOrElse(i) { Medium }
        }
    }

    var sensitivity: Sensitivity = sensitivity
        @Synchronized set(value) {
            field = value
            reset()
        }

    /** A finished swing that was good enough to be part of a double twist. */
    private class Swing(val sign: Int, val startNs: Long, val endNs: Long, val angle: Float, val strong: Boolean)

    // The swing in progress.
    private var sign = 0
    private var startNs = 0L
    private var peak = 0f
    private var angle = 0f
    private var longSum = 0f
    private var otherSum = 0f
    private var peakDominant = false

    private val chain = ArrayList<Swing>()
    private var lastNs = Long.MIN_VALUE
    /** Last time the phone was turning noticeably, outside the swing in progress. */
    private var lastBusyNs = Long.MIN_VALUE
    /** When the swing in progress started, how long the phone had been still. */
    private var calmBeforeSwingNs = 0L
    /** Four good swings done: fire at this time if the phone stays still until then. */
    private var fireAtNs = Long.MIN_VALUE
    private var cooldownUntilNs = Long.MIN_VALUE

    @Synchronized
    fun reset() {
        sign = 0
        chain.clear()
        lastNs = Long.MIN_VALUE
        lastBusyNs = Long.MIN_VALUE
        fireAtNs = Long.MIN_VALUE
    }

    /**
     * One gyroscope reading (radians per second; y is the phone's long axis).
     * Returns true once when a double twist finishes.
     */
    @Synchronized
    fun onReading(timeNs: Long, x: Float, y: Float, z: Float): Boolean {
        val dt = if (lastNs == Long.MIN_VALUE) 0f else ((timeNs - lastNs).coerceIn(0, MAX_DT_NS)) / 1e9f
        lastNs = timeNs
        if (timeNs < cooldownUntilNs) return false

        val t = sensitivity.threshold
        val ay = abs(y)
        val other = hypot(x, z)
        val total = hypot(ay, other)
        val ySign = if (y >= 0) 1 else -1
        val active = ay >= t * ACTIVE

        // End the swing in progress when the turning drops off or reverses.
        if (sign != 0 && (!active || ySign != sign)) endSwing(timeNs)

        if (active && sign == 0) {
            sign = ySign
            startNs = timeNs
            peak = 0f
            angle = 0f
            longSum = 0f
            otherSum = 0f
            peakDominant = false
            calmBeforeSwingNs = if (lastBusyNs == Long.MIN_VALUE) Long.MAX_VALUE else timeNs - lastBusyNs
        }
        if (sign != 0) {
            angle += ay * dt
            longSum += ay * dt
            otherSum += other * dt
            if (ay > peak) {
                peak = ay
                peakDominant = ay >= other * DOMINANCE
            }
        } else if (total >= t * ACTIVE) {
            // Turning some other way (picking up, flipping, arm swing): that's not stillness.
            lastBusyNs = timeNs
        }

        // Waiting for stillness after the fourth swing.
        if (fireAtNs != Long.MIN_VALUE) {
            if (total >= t * STILL_AFTER) {
                // More motion right after: it was handling or shaking, not a twist.
                fireAtNs = Long.MIN_VALUE
                chain.clear()
            } else if (timeNs >= fireAtNs) {
                fireAtNs = Long.MIN_VALUE
                chain.clear()
                cooldownUntilNs = timeNs + COOLDOWN_NS
                return true
            }
        }
        return false
    }

    private fun endSwing(timeNs: Long) {
        val t = sensitivity.threshold
        val s = sign
        sign = 0
        lastBusyNs = timeNs
        val duration = timeNs - startNs
        val alongLongAxis = peakDominant && longSum >= otherSum * DOMINANCE_SUM
        val quick = duration <= MAX_SWING_NS
        val strong = alongLongAxis && quick && peak >= t && angle >= MIN_ANGLE
        val soft = alongLongAxis && quick && peak >= t * SOFT && angle >= MIN_ANGLE * SOFT
        if (!strong && !soft) {
            // A real but wrong-shaped turn breaks any chain; a tiny wobble doesn't.
            if (peak >= t * SOFT) chain.clear()
            return
        }
        val swing = Swing(s, startNs, timeNs, angle * s, strong)
        val last = chain.lastOrNull()
        val continues = last != null && last.sign != s && swing.startNs - last.endNs <= MAX_GAP_NS
        if (continues) {
            chain += swing
        } else {
            chain.clear()
            // A double twist starts from stillness, never in the middle of other motion.
            if (strong && calmBeforeSwingNs >= CALM_BEFORE_NS) chain += swing
            return
        }
        if (chain.size > 4) {
            chain.clear()
            fireAtNs = Long.MIN_VALUE
            return
        }
        if (chain.size == 4 && matches()) fireAtNs = timeNs + CALM_AFTER_NS
    }

    private fun matches(): Boolean {
        val (a, b, c, d) = chain
        if (!a.strong || !b.strong || !c.strong) return false
        if (d.endNs - a.startNs > MAX_TOTAL_NS) return false
        // Ends about where it started: out and back twice, not a turn that keeps going.
        val net = abs(a.angle + b.angle + c.angle + d.angle)
        val biggest = chain.maxOf { abs(it.angle) }
        return net <= biggest * MAX_NET
    }

    companion object {
        private const val MS = 1_000_000L
        /** A swing is happening while the long-axis turning is above this share of the threshold. */
        const val ACTIVE = 0.4f
        /** The softer fourth swing: this share of the speed and angle. */
        const val SOFT = 0.6f
        /** At the peak, the long-axis turn must be this many times the other axes. */
        const val DOMINANCE = 1.8f
        /** Over the whole swing, the same, a little looser. */
        const val DOMINANCE_SUM = 1.5f
        /** About 35 degrees. */
        const val MIN_ANGLE = 0.6f
        const val MAX_SWING_NS = 400 * MS
        /** Between one swing ending and the next starting. */
        const val MAX_GAP_NS = 250 * MS
        const val MAX_TOTAL_NS = 1_500 * MS
        const val CALM_BEFORE_NS = 300 * MS
        const val CALM_AFTER_NS = 250 * MS
        /** Stillness after = no turning above this share of the threshold. */
        const val STILL_AFTER = 0.6f
        const val MAX_NET = 0.6f
        const val MAX_DT_NS = 50 * MS
        const val COOLDOWN_NS = 1_500 * MS
    }
}
