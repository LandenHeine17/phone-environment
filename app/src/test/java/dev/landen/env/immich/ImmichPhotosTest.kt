package dev.landen.env.immich

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.SafeModeStore
import dev.landen.env.immich.StandIn.Answer
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.FaceFinder
import dev.landen.env.looks.FoundFace
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Picking, syncing and what ends up on the phone, against a stand-in server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImmichPhotosTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = "a-key-that-is-long-enough"

    private object Backwards : KeySafe {
        override fun lock(secret: String) = secret.reversed()
        override fun unlock(locked: String) = locked.reversed()
    }
    private object NoFaces : FaceFinder {
        override fun find(picture: Bitmap): List<FoundFace> = emptyList()
    }

    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private val jpeg = ByteArrayOutputStream().also { Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()

    @Volatile private var album = listOf(1, 2, 3)
    @Volatile private var mayDownload = true
    @Volatile private var offline = false
    private val server = StandIn { a ->
        when {
            offline -> throw java.io.IOException("nobody there")
            a.path == "/api/server/version" -> Answer(200, """{"major":4,"minor":0,"patch":1}""")
            a.key != key -> Answer(401)
            a.path == "/api/albums" -> Answer(200, """[{"id":"${id(99)}","albumName":"Wallpapers","assetCount":3}]""")
            a.path.startsWith("/api/albums/") -> Answer(200, "{}")
            a.path == "/api/search/metadata" -> Answer(200, """{"assets":{"items":[${album.joinToString(",") { """{"id":"${id(it)}","type":"IMAGE"}""" }}],"nextCursor":null}}""")
            "/original" in a.path && !mayDownload -> Answer(403, """{"message":"Missing required permission: asset.download"}""")
            "/original" in a.path && id(3) in a.path -> Answer(200, "not a picture")
            else -> Answer(200, jpeg)
        }
    }

    @After
    fun close() { scope.cancel(); server.close() }

    private val looks = ModeLooksStore(app, NoFaces)
    private val told = AtomicInteger()
    private fun photos() = ImmichPhotos(app, looks, scope, Backwards).also { p -> p.onChanged = { told.incrementAndGet() } }

    private suspend fun ready(p: ImmichPhotos): ImmichPhotos {
        assertNull(p.connect(server.url, " $key "))
        p.useAlbum(p.albums().getOrThrow().single())
        return p
    }
    private suspend fun until(what: () -> Boolean) = withTimeout(15_000) { while (!what()) delay(50) }
    private fun names(l: List<Uri>) = l.map { it.lastPathSegment }

    @Test
    fun onlyWhatYouPickedShowsAndOnlyThere() = runBlocking {
        val p = ready(photos())
        assertEquals(3, p.state.value.photos.size)
        assertTrue("nothing shows by itself", p.ready(Place.Home).isEmpty() && p.ready(Place.Lock).isEmpty())
        p.pick(id(1), Place.Home, true)
        p.pick(id(2), Place.Home, true)
        p.pick(id(2), Place.Lock, true)
        until { p.ready(Place.Home).size == 2 && told.get() > 0 }
        assertEquals(listOf("${id(1)}.jpg", "${id(2)}.jpg"), names(p.ready(Place.Home)))
        assertEquals(listOf("${id(2)}.jpg"), names(p.ready(Place.Lock)))
        assertTrue("the third was never copied", server.asked.none { "/original" in it.path && id(3) in it.path })

        val again = photos()
        assertEquals("it's all there after a restart", p.state.value.home to p.state.value.lock, again.state.value.home to again.state.value.lock)
        assertEquals(names(p.ready(Place.Home)), names(again.ready(Place.Home)))
    }

    @Test
    fun itFollowsTheAlbum() = runBlocking {
        val p = ready(photos())
        p.pick(id(1), Place.Home, true)
        p.pick(id(2), Place.Home, true)
        until { p.ready(Place.Home).size == 2 }
        album = listOf(4, 2, 3)
        p.sync()
        assertEquals("a new one is there to pick, and a removed one is gone", listOf(4, 2, 3).map(::id), p.state.value.photos)
        assertEquals("the new one doesn't show until you pick it", listOf("${id(2)}.jpg"), names(p.ready(Place.Home)))
        album = listOf(1, 2, 3)
        p.sync()
        assertEquals("back in the album, still picked", 2, p.ready(Place.Home).size)
    }

    @Test
    fun withNoConnectionThePhotosStay() = runBlocking {
        val p = ready(photos())
        p.pick(id(1), Place.Lock, true)
        until { p.ready(Place.Lock).size == 1 }
        server.close()
        p.sync()
        assertEquals(1, p.ready(Place.Lock).size)
        assertTrue(p.state.value.problem!!.startsWith("Couldn't reach Immich"))
        assertEquals(3, p.state.value.photos.size)
    }

    @Test
    fun aPickThatCouldntBeCopiedWaitsForSyncNow() = runBlocking {
        val p = ready(photos())
        offline = true
        p.pick(id(1), Place.Home, true)
        until { p.state.value.problem != null && p.state.value.waiting == 1 }
        val again = photos()
        assertEquals("also after a restart", 1, again.state.value.waiting)
        offline = false
        val before = server.asked.size
        delay(1_500)
        assertEquals("nothing is asked until you say so", before, server.asked.size)
        again.sync()
        assertEquals(1, again.ready(Place.Home).size)
        assertEquals(0, again.state.value.waiting)
    }

    @Test
    fun aFileAndroidCantOpenUsesImmichsOwnCopy() = runBlocking {
        val p = ready(photos())
        p.pick(id(3), Place.Home, true)
        until { p.ready(Place.Home).size == 1 }
        assertFalse(p.state.value.soft)
    }

    @Test
    fun aKeyThatCantDownloadStillWorks() = runBlocking {
        mayDownload = false
        val p = ready(photos())
        p.pick(id(1), Place.Home, true)
        until { p.ready(Place.Home).size == 1 }
        assertTrue("and it says so", p.state.value.soft)
        mayDownload = true
        assertNull(p.connect(server.url, key))
        assertFalse(p.state.value.soft)
        p.sync()
        assertEquals("the full photo now", 1, p.ready(Place.Home).size)
    }

    @Test
    fun aWrongKeyIsNotKeptAndDisconnectingForgetsEverything() = runBlocking {
        val p = photos()
        assertTrue(p.connect(server.url, "some-other-key-entirely")!!.contains("didn't accept that key"))
        assertFalse(p.state.value.connected)
        ready(p)
        p.pick(id(1), Place.Home, true)
        until { p.ready(Place.Home).size == 1 }
        val stored = app.getSharedPreferences("immich", 0).all.values.joinToString()
        assertFalse("the key is only stored locked", key in stored)
        p.disconnect()
        assertEquals(ImmichState(), p.state.value)
        assertTrue(app.getSharedPreferences("immich", 0).all.isEmpty())
        assertFalse(File(app.filesDir, "looks/immich").exists())
    }

    @Test
    fun homeFallsBackWithoutPicks() {
        val look = ModeLook(Backdrop.Immich, 0.2f)
        assertEquals("a backup restored on another phone", Backdrop.Tinted, looks.withoutMissingPicture(ModeLooksStore.BACKGROUND, look).backdrop)
        looks.pickedForHome = { listOf(Uri.parse("file:///x.jpg")) }
        assertEquals(look, looks.withoutMissingPicture(ModeLooksStore.BACKGROUND, look))
        assertTrue(look.showsPicture && look.movesOn)
    }

    @Test
    fun theLockScreenChangesWhenItsDue() {
        val s = LockState(Backdrop.Immich, every = 60, changedAt = 1_000_000)
        assertFalse(LockScreen.isDue(s, 1_000_000 + 59 * 60_000L))
        assertTrue(LockScreen.isDue(s, 1_000_000 + 60 * 60_000L))
        assertTrue("the clock was set back", LockScreen.isDue(s, 5))
        assertTrue(LockScreen.isDue(s.copy(every = 0), 1_000_001))
        assertFalse(LockScreen.isDue(s.copy(source = null), Long.MAX_VALUE))
        val one = s.copy(source = Backdrop.Photo, every = 0)
        assertFalse("one photo stays up", LockScreen.isDue(one, Long.MAX_VALUE))
        assertTrue("unless it never got there", LockScreen.isDue(one.copy(problem = "No"), 1))
        val from = (1..4).map { Uri.parse("file:///$it.jpg") }
        var turn = 0L
        var shown: String? = null
        val seen = mutableSetOf<String?>()
        repeat(60) { i ->
            // The picks change now and then.
            val (t, next) = LockScreen.pick(if (i % 7 == 3) from.drop(1) else from, turn, shown)
            assertTrue("a different one each time", next.lastPathSegment != shown)
            turn = t; shown = next.lastPathSegment; seen += shown
        }
        assertEquals(4, seen.size)
        assertEquals("the only one stays", from[0], LockScreen.pick(from.take(1), 5, "1.jpg").second)
    }

    @Test
    fun theLockScreenKeepsWhatWasOnAndTakesOtherSources() = runBlocking {
        val prefs = app.getSharedPreferences(LockScreen.PREFS, 0)
        val p = photos()
        fun lock() = LockScreen(app, p, looks, SafeModeStore(app), scope)
        assertEquals(null, lock().state.value.source)
        // Up to v0.1.139 it was only on or off.
        prefs.edit().putBoolean("on", true).putInt("every", 1440).commit()
        assertEquals(LockState(Backdrop.Immich, 1440), lock().state.value)
        val l = lock()
        l.use(Backdrop.Album)
        assertEquals(Backdrop.Album, lock().state.value.source)
        l.use(null)
        assertFalse(lock().state.value.on)
        assertEquals("nothing of its own is up", null, l.showing())
    }

    @Test
    fun oneScreensPicturesCanGoOnTheOther() = runBlocking {
        val resolver = app.contentResolver
        val from = File(app.cacheDir, "a.jpg").apply { writeBytes(jpeg) }
        val home = ModeLooksStore.BACKGROUND
        val lock = ModeLooksStore.LOCK
        assertFalse("nothing to copy yet", looks.copyPictures(home, lock, Backdrop.Photo, resolver))
        assertTrue(looks.savePhoto(home, Uri.fromFile(from)))
        assertTrue(looks.copyPictures(home, lock, Backdrop.Photo, resolver))
        assertTrue(looks.photoFile(lock).exists() && looks.photoFile(home).exists())
        assertEquals(2, looks.saveAlbumPhotos(home, List(2) { Uri.fromFile(from) }, resolver))
        assertTrue(looks.copyPictures(home, lock, Backdrop.Album, resolver))
        assertEquals(2, looks.albumPhotos(lock).size)
        assertEquals("Home keeps its own", 2, looks.albumPhotos(home).size)

        val p = photos()
        p.pick(id(1), Place.Home, true)
        p.pick(id(2), Place.Lock, true)
        p.pickTheSame(Place.Home, Place.Lock)
        assertEquals(setOf(id(1)), p.state.value.lock)
        assertEquals(setOf(id(1)), p.state.value.home)
    }
}
