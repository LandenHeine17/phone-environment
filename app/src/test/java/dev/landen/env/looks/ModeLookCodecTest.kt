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

    @Test
    fun albumsKeepHowOftenTheyMoveOnAndOldLooksStillRead() {
        val album = ModeLook(Backdrop.Album, dim = 0.2f, albumEvery = 5)
        assertEquals(album, ModeLookCodec.decode(ModeLookCodec.encode(album)))
        assertEquals(true, album.showsPicture)
        assertEquals(false, ModeLook(Backdrop.Tinted).showsPicture)
        // A look saved before albums existed reads with the default.
        assertEquals(15, ModeLookCodec.decode("Photo|0.30|false|false")!!.albumEvery)
        // An odd number falls back to the default.
        assertEquals(15, ModeLookCodec.decode("Album|0.30|false|false|7")!!.albumEvery)
        assertEquals(0, ModeLookCodec.decode("Album|0.30|false|false|0")!!.albumEvery)
    }
}
