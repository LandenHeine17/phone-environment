package dev.landen.env.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeLookCodecTest {
    @Test
    fun roundTrips() {
        val look = ModeLook(Backdrop.Photo, dim = 0.55f, grayscale = true, quietStatusBar = false)
        assertEquals(look, ModeLookCodec.decode(ModeLookCodec.encode(look)))
        assertEquals(ModeLook(), ModeLookCodec.decode(ModeLookCodec.encode(ModeLook())))
    }

    @Test
    fun junkIsIgnored() {
        assertNull(ModeLookCodec.decode(null))
        assertNull(ModeLookCodec.decode("Sparkles|0.3"))
        assertNull(ModeLookCodec.decode("Tinted"))
        assertEquals(0.85f, ModeLookCodec.decode("Gradient|9")!!.dim)
        assertEquals(0.3f, ModeLookCodec.decode("Gradient|abc")!!.dim)
    }
}
