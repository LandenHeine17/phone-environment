package dev.landen.env.looks

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.Contrast
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.plane.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures behind the screens that were black: which screen shows what, and that you can read what's on top. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenPicturesTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun offUntilYouTurnItOnThenEveryScreenIsTheSameAsHome() {
        val looks = ModeLooksStore(app)
        assertTrue(PictureScreen.entries.all { looks.screens.value.source(it) == null })
        looks.setScreens(ScreenPictures(on = true))
        assertTrue(PictureScreen.entries.all { ModeLooksStore(app).screens.value.source(it) == ModeLooksStore.BACKGROUND })
    }

    @Test
    fun eachScreenCanHaveItsOwnOrStayBlack() {
        val s = ScreenPictures(on = true, another = true).with(PictureScreen.Notes, PicturePick.Own).with(PictureScreen.Settings, PicturePick.Black)
        assertEquals(ModeLooksStore.OTHERS, s.source(PictureScreen.Feed))
        assertEquals(PictureScreen.Notes.id, s.source(PictureScreen.Notes))
        assertNull(s.source(PictureScreen.Settings))
        assertEquals(s, ScreenPictures.decode(s.encode()))
        assertEquals("choices wait while it's off", s, s.copy(on = false).copy(on = true))
        assertEquals("back to the same", ScreenPictures(on = true, another = true), s.with(PictureScreen.Notes, PicturePick.Shared).with(PictureScreen.Settings, PicturePick.Shared))
        assertNull(ScreenPictures.decode(null))
        assertEquals("a screen from another version", ScreenPictures(on = true), ScreenPictures.decode("on=true;Sparkle=Own;Feed=Blue"))
    }

    @Test
    fun everyRoomBesidesHomeHasAPlaceForOne() {
        assertEquals(Room.entries.toSet() - Room.Home, PictureScreen.entries.mapNotNull { it.room }.toSet())
        val ids = PictureScreen.entries.map { it.id }
        assertEquals("never shared with each other, Home or a mode", ids.size, ids.filter { it < ModeLooksStore.OTHERS }.toSet().size)
    }

    @Test
    fun textReadsOnTheBrightestPicture() {
        for (b in listOf(0f, 0.05f, 0.2f, 0.5f, 0.8f, 1f)) {
            val shade = PictureShade.of(b)
            val light = Math.pow(b.toDouble(), 1 / 2.2)
            val under = (light * (1 - shade) * 255).toInt()
            assertTrue("$b under $shade", under <= PictureShade.BEHIND_TEXT.toArgb().and(0xFF) + 1)
        }
        assertTrue("a dark picture keeps more of itself", PictureShade.of(0.05f) < PictureShade.of(0.9f))
        assertTrue("the slider only makes it darker", PictureShade.of(0.5f, 0.4f) > PictureShade.of(0.5f))
        val seen = ArrayList<Int>()
        rule.setContent {
            EnvTheme(accent = androidx.compose.ui.graphics.Color(0xFF3B2A8C)) {
                WithPicture(ScreenPicture(ImageBitmap(4, 4), 0.7f)) {
                    val c = MaterialTheme.colorScheme
                    seen += listOf(c.onSurface, c.onSurfaceVariant, c.primary, c.error).map { it.toArgb() }
                }
            }
        }
        rule.waitForIdle()
        assertTrue(seen.isNotEmpty() && seen.all { Contrast.ratio(it, PictureShade.BEHIND_TEXT.toArgb()) >= 4.4 })
    }

    @Test
    fun aPhotoIsReadOnceAndItsBrightnessKnown() {
        val looks = ModeLooksStore(app, NoFaces)
        fun save(id: Long, color: Int) = looks.photoFile(id).let { f ->
            f.parentFile!!.mkdirs()
            f.outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(f)
        }
        val white = looks.loadPicture(save(PictureScreen.Notes.id, android.graphics.Color.WHITE), 100, 100)!!
        assertTrue(white.brightness > 0.95f)
        assertEquals("cut down to what covers the screen", 100, white.image.height)
        val black = looks.loadPicture(save(PictureScreen.Feed.id, android.graphics.Color.BLACK), 100, 100)!!
        assertTrue(black.brightness < 0.02f)
        assertNotNull(looks.readyPicture(Uri.fromFile(looks.photoFile(PictureScreen.Notes.id)), 100, 100))
        assertNull(looks.loadPicture(Uri.fromFile(looks.photoFile(-99)), 100, 100))
    }

    @Test
    fun turningItOnDoesNotStartTheScreenOver() {
        val on = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            EnvTheme {
                WithPicture(if (on.value) ScreenPicture(null, 0.5f) else null) {
                    val n = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
                    androidx.compose.material3.TextButton(onClick = { n.intValue++ }) { Text("count ${n.intValue}") }
                }
            }
        }
        rule.onNodeWithText("count 0").performClick()
        on.value = true
        rule.onNodeWithText("count 1").assertExists()
    }
}

/** Finds nothing, for tests that aren't about faces. */
private object NoFaces : FaceFinder {
    override fun find(picture: Bitmap): List<FoundFace> = emptyList()
}
