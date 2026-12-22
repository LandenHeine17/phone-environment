package dev.landen.env.voice

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Spots a double chop, the shake Motorola phones use for the flashlight: two quick chops with the
 * forearm. Pure Kotlin so it can be tested with made-up motion.
 *
 * It reads movement (acceleration without gravity) and turning (the gyroscope). Two chops are at
 * least four hard pushes in a row, each the opposite way from the one before (down, stop, back up,
 * down, stop). One chop and back is three at most, so it never counts.
 *
 * How it stays out of the twist's way: a chop swings the phone around its width or its face, a
 * twist turns it around its long axis. If the turning was mostly around the long axis, it's a
 * twist and never a shake (and [TwistDetector] asks for the opposite). A bump, a drop on the table
 * or a jump barely turns the phone at all, so those don't count either.
 *
 * Readings arrive on the sensor thread and settings change on the main one, hence the locks.
 */
class ShakeDetector(sensitivity: Sensitivity = Sensitivity.Medium) {

    enum class Sensitivity(
        /** How hard a push has to be, in meters per second squared (gravity left out; 9.8 is 1 g). */
        val threshold: Float,
    ) {
        Low(26f),
        Medium(18f),
        High(12f);

        companion object {
            fun of(i: Int): Sensitivity = entries.getOrElse(i) { Medium }
        }
    }

    var sensitivity: Sensitivity = sensitivity
        @Synchronized set(value) {
            field = value
            reset()
        }

    private class Push(var x: Float, var y: Float, var z: Float, var size: Float, var peakNs: Long, val startNs: Long) {
        /** -1 = straight the other way, 1 = the same way. */
        fun cos(ox: Float, oy: Float, oz: Float, osize: Float): Float =
            if (size <= 0f || osize <= 0f) 0f else (x * ox + y * oy + z * oz) / (size * osize)
    }

    private class Turn(val ns: Long, val long: Float, val across: Float)

    private var current: Push? = null
    private val chain = ArrayDeque<Push>()
    private val turns = ArrayDeque<Turn>()
    /** When this bout of shaking began, after a moment of calm. */
    private var boutStartNs = Long.MIN_VALUE
    private var lastPushNs = Long.MIN_VALUE
    private var cooldownUntilNs = Long.MIN_VALUE

    @Synchronized
    fun reset() {
        current = null
        chain.clear()
        turns.clear()
        boutStartNs = Long.MIN_VALUE
        lastPushNs = Long.MIN_VALUE
    }

    /** One gyroscope reading, radians per second (y is the phone's long axis). */
    @Synchronized
    fun onTurn(timeNs: Long, x: Float, y: Float, z: Float) {
        turns.addLast(Turn(timeNs, abs(y), hypot(x, z)))
        while (turns.isNotEmpty() && timeNs - turns.first().ns > WINDOW_NS) turns.removeFirst()
    }

    /** One movement reading, gravity left out. Returns true once when a double chop finishes. */
    @Synchronized
    fun onMove(timeNs: Long, x: Float, y: Float, z: Float): Boolean {
        val size = sqrt(x * x + y * y + z * z)
        val weak = sensitivity.threshold * WEAK
        if (timeNs < cooldownUntilNs) {
            // Still shaking: the same bout goes on, so it can't open again until you stop.
            if (size >= weak) lastPushNs = timeNs
            return false
        }

        val c = current
        if (c != null) {
            val reversed = size >= weak && c.cos(x, y, z, size) < REVERSED
            if (reversed || size < weak * 0.6f) {
                current = null
                if (finish(c, timeNs)) return true
            } else if (size > c.size) {
                c.x = x; c.y = y; c.z = z; c.size = size; c.peakNs = timeNs
            }
        }
        if (current == null && size >= weak) {
            if (lastPushNs == Long.MIN_VALUE || timeNs - lastPushNs > CALM_NS) {
                boutStartNs = timeNs
                chain.clear()
            }
            current = Push(x, y, z, size, timeNs, timeNs)
        }
        if (current != null) lastPushNs = timeNs
        return false
    }

    /** A push ended: add it to the chain and see if the chain is a double chop now. */
    private fun finish(p: Push, nowNs: Long): Boolean {
        val last = chain.lastOrNull()
        if (last != null) {
            val gap = p.peakNs - last.peakNs
            val cos = last.cos(p.x, p.y, p.z, p.size)
            when {
                gap > GAP_NS -> chain.clear()
                cos < REVERSED -> if (gap < MIN_GAP_NS) {
                    // Rattling (dropped on a table), faster than an arm can go.
                    chain.clear()
                    return false
                }
                // The same push with a dip in the middle, or the pull of the swing itself: keep the bigger one.
                p.size > last.size && cos > SAME -> { chain.removeLast() }
                else -> return false
            }
        }
        chain.addLast(p)
        while (chain.size > PUSHES) chain.removeFirst()
        if (chain.size < PUSHES) return false
        if (chain.count { it.size >= sensitivity.threshold } < STRONG_PUSHES) return false
        val start = chain.first().startNs
        if (nowNs - start > WINDOW_NS) return false
        // Shaking that's been going on for a while (running, dancing) isn't a double chop.
        if (nowNs - boutStartNs > BOUT_NS) return false
        if (!turnedLikeAChop(start)) return false
        current = null
        chain.clear()
        cooldownUntilNs = nowNs + COOLDOWN_NS
        return true
    }

    private fun turnedLikeAChop(fromNs: Long): Boolean {
        var long = 0f
        var across = 0f
        for (t in turns) if (t.ns >= fromNs - LEAD_NS) {
            if (t.long > long) long = t.long
            if (t.across > across) across = t.across
        }
        return across >= MIN_TURN && across > long
    }

    companion object {
        private const val MS = 1_000_000L
        const val PUSHES = 4
        const val STRONG_PUSHES = 2
        /** The other pushes in the chain can be this much softer. */
        const val WEAK = 0.5f
        const val REVERSED = -0.35f
        const val SAME = 0.35f
        /** A chop turns the phone at least this fast around its width or face, radians per second. */
        const val MIN_TURN = 2.8f
        const val MIN_GAP_NS = 50 * MS
        const val GAP_NS = 480 * MS
        const val WINDOW_NS = 1_800 * MS
        const val CALM_NS = 350 * MS
        const val BOUT_NS = 1_900 * MS
        const val LEAD_NS = 150 * MS
        const val COOLDOWN_NS = 1_500 * MS
    }
}
