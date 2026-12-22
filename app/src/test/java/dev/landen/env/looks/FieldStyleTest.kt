package dev.landen.env.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldStyleTest {
    @Test
    fun starterModesGetTheirFeel() {
        assertEquals(FieldStyle.Neutral, FieldStyle.forMode("Free"))
        assertEquals(FieldStyle.Plain, FieldStyle.forMode("Class"))
        assertEquals(FieldStyle.Bright, FieldStyle.forMode("Build & Work"))
        assertEquals(FieldStyle.Warm, FieldStyle.forMode("Wind-down"))
    }

    @Test
    fun windDownIsWarmDimAndSlower() {
        val w = FieldStyle.forMode("Wind-down")
        assertTrue(w.warm)
        assertFalse(w.dotGrid)
        assertTrue(w.stiffness < FieldStyle.Neutral.stiffness)
        assertFalse(FieldStyle.forMode("Class").parallax)
    }
}
