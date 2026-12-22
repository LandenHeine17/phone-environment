package dev.landen.env.core.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Keeps text and the color behind it from clashing. Plain math on 0xAARRGGBB ints (no Android), so
 * it's unit tested. Uses the WCAG contrast ratio: 4.5 is comfortable for normal text, 3 for big text.
 */
object Contrast {
    const val TEXT = 4.5f
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF15121C.toInt()

    fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** White or near-black, whichever reads better on [background]. */
    fun onColor(background: Int): Int = if (ratio(WHITE, background) >= ratio(INK, background)) WHITE else INK

    /**
     * [color], nudged toward white (on dark [background]) or ink (on light) just far enough to reach
     * [min] contrast. Keeps its hue as much as it can.
     */
    fun ensure(color: Int, background: Int, min: Float = TEXT): Int {
        if (ratio(color, background) >= min) return color
        val toward = onColor(background)
        var c = color
        for (i in 1..20) {
            c = mix(color, toward, i / 20f)
            if (ratio(c, background) >= min) return c
        }
        return toward
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 0xFF
            val y = (b shr shift) and 0xFF
            return (x + (y - x) * t).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
