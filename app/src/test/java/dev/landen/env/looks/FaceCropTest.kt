package dev.landen.env.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which part of a photo the S24's tall screen shows. */
class FaceCropTest {
    private val screenW = 1080
    private val screenH = 2340
    private fun face(cx: Float, cy: Float = 0.4f, size: Float = 0.1f) = FaceBox(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
    private fun crop(w: Int, h: Int, vararg f: FaceBox) = FaceCrop.window(w, h, f.toList(), screenW, screenH)
    private fun FaceCrop.Window.has(f: FaceBox) = f.left >= left - 0.001f && f.right <= left + width + 0.001f && f.top >= top - 0.001f && f.bottom <= top + height + 0.001f

    @Test
    fun noFacesIsTheMiddle() {
        val c = crop(4000, 3000)
        assertEquals(0.5f, c.left + c.width / 2, 0.001f)
        assertEquals(1f, c.height, 0f)
        assertEquals("the screen's shape", screenW / screenH.toFloat(), c.width * 4000 / 3000, 0.001f)
    }

    @Test
    fun aFaceAtTheEdgeIsShownWhole() {
        for (x in listOf(0.06f, 0.14f, 0.3f, 0.5f, 0.8f, 0.94f)) {
            val f = face(x)
            assertTrue("face at $x", crop(4000, 3000, f).has(f))
        }
        val c = crop(4000, 3000, face(0.3f))
        assertEquals("and in the middle where there's room", 0.3f, c.left + c.width / 2, 0.01f)
    }

    @Test
    fun aGroupThatFitsIsAllThere() {
        val two = listOf(face(0.70f), face(0.88f))
        val c = crop(4000, 3000, *two.toTypedArray())
        assertTrue(two.all { c.has(it) })
    }

    @Test
    fun aGroupThatDoesNotFitKeepsTheMostWholeFaces() {
        val alone = face(0.1f)
        val pair = listOf(face(0.72f), face(0.88f))
        val c = crop(4000, 3000, alone, *pair.toTypedArray())
        assertTrue(pair.all { c.has(it) })
        // Two faces too far apart to both fit: one whole one, not two halves.
        val far = listOf(face(0.3f, size = 0.16f), face(0.7f, size = 0.16f))
        val one = crop(4000, 3000, *far.toTypedArray())
        assertEquals(1, far.count { one.has(it) })
        // The nearer (bigger) one wins.
        val big = face(0.2f, size = 0.22f)
        assertTrue(crop(4000, 3000, big, face(0.8f, size = 0.08f)).has(big))
    }

    @Test
    fun aFaceBiggerThanTheScreenIsCentered() {
        val c = crop(4000, 3000, FaceBox(0.3f, 0f, 0.9f, 1f))
        assertEquals(0.6f, c.left + c.width / 2, 0.01f)
    }

    @Test
    fun aVeryTallPictureMovesUpAndDown() {
        val f = face(0.5f, cy = 0.08f, size = 0.1f)
        val c = crop(1000, 4000, f)
        assertEquals(1f, c.width, 0f)
        assertTrue(c.has(f))
    }

    @Test
    fun whatWasFoundIsKept() {
        val p = PhotoFaces(4000, 3000, 90, listOf(face(0.2f), face(0.5f)))
        assertEquals(p, PhotoFaces.decode(p.encode()))
        val none = PhotoFaces(10, 20)
        assertEquals(none, PhotoFaces.decode(none.encode()))
        assertNull(PhotoFaces.decode("nonsense"))
        assertNull(PhotoFaces.decode(null))
    }
}
