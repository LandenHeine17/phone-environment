package dev.landen.env.looks

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Photos as the screens get them: cut around the faces, the right way up, and looked at only once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoReaderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** Its "face" is the red square, wherever that is, and the green stripe is on top of its head. */
    private class RedSquares : FaceFinder {
        var looked = 0
        override fun find(picture: Bitmap): List<FoundFace> {
            looked++
            val px = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
            fun spots(test: (Int) -> Boolean) = px.indices.filter { test(px[it]) }.map { it % picture.width to it / picture.width }
            val red = spots { Color.red(it) > 180 && Color.green(it) < 80 && Color.blue(it) < 80 }
            val green = spots { Color.green(it) > 180 && Color.red(it) < 80 && Color.blue(it) < 80 }
            if (red.isEmpty() || green.isEmpty()) return emptyList()
            val lean = when {
                green.maxOf { it.second } <= red.minOf { it.second } + 4 -> 2f
                green.minOf { it.second } >= red.maxOf { it.second } - 4 -> 178f
                else -> 88f
            }
            val box = FaceBox(
                red.minOf { it.first } / picture.width.toFloat(), red.minOf { it.second } / picture.height.toFloat(),
                (red.maxOf { it.first } + 1) / picture.width.toFloat(), (red.maxOf { it.second } + 1) / picture.height.toFloat(),
            )
            return listOf(FoundFace(box, lean))
        }
    }

    private fun photo(w: Int, h: Int, faceX: Int, faceY: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).apply {
            drawColor(Color.BLUE)
            drawRect(faceX - 30f, faceY - 50f, faceX + 30f, faceY - 30f, Paint().apply { color = Color.GREEN })
            drawRect(faceX - 30f, faceY - 30f, faceX + 30f, faceY + 30f, Paint().apply { color = Color.RED })
        }
    }

    private fun turn(b: Bitmap, by: Float) = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(by) }, false)

    private fun save(name: String, b: Bitmap, note: Int? = null): Uri {
        val f = File(app.filesDir, name)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        if (note != null) ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$note") }.saveAttributes()
        return Uri.fromFile(f)
    }

    /** Where the red square is in what the screen gets, or null. */
    private fun red(p: Picture): Pair<Int, Int>? {
        val b = p.image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val at = (0 until b.width).flatMap { x -> (0 until b.height).map { y -> x to y } }.filter { (x, y) -> b.getPixel(x, y).let { Color.red(it) > 150 && Color.blue(it) < 110 && Color.green(it) < 110 } }
        return if (at.isEmpty()) null else at.map { it.first }.average().toInt() to at.map { it.second }.average().toInt()
    }

    @Test
    fun aFaceAtTheSideIsInThePicture() {
        val eyes = RedSquares()
        val uri = save("side.jpg", photo(800, 600, 80, 300), note = 1)
        val p = PhotoReader(app, eyes).open(uri, 108, 234)
        assertEquals("exactly the screen", 108 to 234, p.image.width to p.image.height)
        val (x, y) = red(p)!!
        assertTrue("the whole face is there, at $x, $y", x in 20..60 && y in 100..135)
        assertEquals("looked at once", 1, eyes.looked)
        val again = PhotoReader(app, eyes)
        assertTrue(again.knows(uri))
        assertNotNull(again.read(uri, 108, 234))
        assertEquals("also after a restart", 1, eyes.looked)
    }

    @Test
    fun aPhotoHeldUprightStandsUp() {
        // The camera saves it lying on its side, with a note to turn it a quarter to the right.
        val upright = photo(600, 800, 150, 200)
        val p = PhotoReader(app, RedSquares()).open(save("note.jpg", turn(upright, 270f), note = 6), 108, 234)
        val (x, y) = red(p)!!
        assertTrue("a quarter of the way down, at $x, $y", x in 25..85 && y in 45..75)
    }

    @Test
    fun anOldCopyThatLostItsNoteIsPutUpright() {
        for (by in listOf(90f, 270f)) {
            val upright = photo(600, 800, 150, 200)
            val uri = save("lost$by.jpg", turn(upright, by))
            val reader = PhotoReader(app, RedSquares())
            assertEquals((360 - by.toInt()) % 360, reader.facesIn(uri)!!.turn)
            val p = reader.open(uri, 108, 234)
            assertEquals(108 to 234, p.image.width to p.image.height)
            val (x, y) = red(p)!!
            assertTrue("turned $by: at $x, $y", x in 25..85 && y in 45..75)
        }
    }

    @Test
    fun aNewCopyIsUprightAndSharp() {
        val from = save("camera.jpg", turn(photo(600, 800, 150, 200), 270f), note = 6)
        val to = File(app.filesDir, "copy.jpg")
        val eyes = RedSquares()
        val reader = PhotoReader(app, eyes)
        assertTrue(reader.copy(from, to, 300, 700))
        val faces = reader.facesIn(Uri.fromFile(to))!!
        assertEquals("tall, and as high as the screen", 525 to 700, faces.width to faces.height)
        assertEquals(0, faces.turn)
        assertEquals(1, faces.faces.size)
    }

    @Test
    fun everyScreenSharesOnePictureAndItOnlyMovesOnWhenAsked() = runBlocking {
        val looks = ModeLooksStore(app, RedSquares())
        val dir = looks.albumDir(ModeLooksStore.BACKGROUND).apply { mkdirs() }
        repeat(3) { i -> File(dir, "%03d.jpg".format(i)).outputStream().use { photo(400, 300, 60 + 100 * i, 150).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        looks.setBackground(ModeLook(Backdrop.Album, albumEvery = 0))
        assertEquals(3, looks.albumPhotos(ModeLooksStore.BACKGROUND).size)
        val shown = looks.shown.of(ModeLooksStore.BACKGROUND)
        assertSame(shown, looks.shown.of(ModeLooksStore.BACKGROUND))
        val one = withTimeoutOrNull(15_000) { shown.first { it != null } }
        assertNotNull("the first one", one)
        assertSame("another screen gets that very one", one, shown.value)
        looks.shown.next()
        assertNotNull("the next one", withTimeoutOrNull(15_000) { shown.first { it != null && it !== one } })
    }
}
