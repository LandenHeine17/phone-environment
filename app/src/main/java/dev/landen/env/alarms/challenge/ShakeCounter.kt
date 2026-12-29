package dev.landen.env.alarms.challenge

import kotlin.math.sqrt

/**
 * Counts shakes: one for each hard push, however you hold the phone. Not [dev.landen.env.voice.ShakeDetector],
 * which looks for exactly two chops and nothing more. Pure, tested.
 */
class ShakeCounter(level: Int, private val gravityIncluded: Boolean = false) {
    /** How hard a push has to be, in m/s² without gravity. Walking stays under 6. */
    private val hard = floatArrayOf(9f, 13f, 19f)[level.coerceIn(0, 2)]
    private val g = FloatArray(3)
    private var knowsGravity = false
    private var pushing = false
    /** Which way the last push went. The way back is a push of its own, even when no reading caught the turn. */
    private val way = FloatArray(3)
    private var last = Long.MIN_VALUE / 2

    var count = 0
        private set

    /** True when this reading finished a shake. */
    fun onReading(ns: Long, x0: Float, y0: Float, z0: Float): Boolean {
        var x = x0; var y = y0; var z = z0
        if (gravityIncluded) {
            val keep = if (knowsGravity) 0.92f else 0f
            knowsGravity = true
            g[0] = keep * g[0] + (1 - keep) * x; g[1] = keep * g[1] + (1 - keep) * y; g[2] = keep * g[2] + (1 - keep) * z
            x -= g[0]; y -= g[1]; z -= g[2]
        }
        val size = sqrt(x * x + y * y + z * z)
        if (pushing) {
            val back = x * way[0] + y * way[1] + z * way[2] < 0
            if (size < hard * 0.55f || back) pushing = false
            if (!back) return false
        }
        if (size < hard || ns - last < GAP_NS) return false
        pushing = true
        way[0] = x; way[1] = y; way[2] = z
        last = ns
        count++
        return true
    }

    private companion object { const val GAP_NS = 180_000_000L }
}
