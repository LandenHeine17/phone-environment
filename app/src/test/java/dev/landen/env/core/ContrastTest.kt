package dev.landen.env.core

import dev.landen.env.core.theme.Contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    private val nearBlack = 0xFF0B0D12.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun brightColorsGetDarkText() {
        val yellow = 0xFFFFD54F.toInt()
        assertEquals(0xFF15121C.toInt(), Contrast.onColor(yellow))
        assertEquals(white, Contrast.onColor(nearBlack))
    }

    @Test
    fun darkAccentsAreLiftedOnDarkPanels() {
        val navy = 0xFF1A237E.toInt()
        assertTrue(Contrast.ratio(navy, nearBlack) < 4.5)
        val fixed = Contrast.ensure(navy, nearBlack)
        assertTrue(Contrast.ratio(fixed, nearBlack) >= 4.5)
    }

    @Test
    fun readableColorsStayAsTheyAre() {
        val sky = 0xFF8AB4F8.toInt()
        assertEquals(sky, Contrast.ensure(sky, nearBlack))
    }
}
