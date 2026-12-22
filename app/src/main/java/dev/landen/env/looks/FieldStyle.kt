package dev.landen.env.looks

/**
 * M11: how a mode colors the space behind every room. Modes recolor the whole plane, not only Home.
 * Picked from the mode's name, so your own modes get the closest feel (plain Kotlin, unit tested).
 */
data class FieldStyle(
    /** 0 = no glow, 1 = full. */
    val glow: Float,
    /** The field moves at 0.3× the camera, so you feel the distance. */
    val parallax: Boolean,
    /** Stars in the space between rooms (named for the old dot grid; kept so saved styles still match). */
    val dotGrid: Boolean,
    /** Shifts the mode color toward amber and dims it. */
    val warm: Boolean,
    /** Spring stiffness for the camera; lower = slower. */
    val stiffness: Float,
) {
    companion object {
        val Neutral = FieldStyle(glow = 0.7f, parallax = true, dotGrid = true, warm = false, stiffness = 300f)
        /** Class: cool and plain, glow at half, no parallax. */
        val Plain = FieldStyle(glow = 0.35f, parallax = false, dotGrid = true, warm = false, stiffness = 320f)
        /** Build & Work: your accent, full glow. */
        val Bright = FieldStyle(glow = 1f, parallax = true, dotGrid = true, warm = false, stiffness = 340f)
        /** Wind-down: warm and dim, glow low, no dot grid, slower springs. */
        val Warm = FieldStyle(glow = 0.25f, parallax = true, dotGrid = false, warm = true, stiffness = 190f)

        fun forMode(name: String): FieldStyle {
            val n = name.lowercase()
            return when {
                listOf("wind", "sleep", "night", "bed", "rest").any { it in n } -> Warm
                listOf("class", "school", "lecture", "study").any { it in n } -> Plain
                listOf("build", "work", "focus", "deep").any { it in n } -> Bright
                else -> Neutral
            }
        }
    }
}
