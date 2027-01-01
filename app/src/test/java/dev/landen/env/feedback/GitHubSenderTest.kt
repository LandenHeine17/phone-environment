package dev.landen.env.feedback

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.immich.KeySafe
import dev.landen.env.immich.StandIn
import dev.landen.env.immich.StandIn.Answer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Sending notes with pictures, against a stand-in for GitHub. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GitHubSenderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val key = "github_pat_" + "a".repeat(40)

    private object Backwards : KeySafe {
        override fun lock(secret: String) = secret.reversed()
        override fun unlock(locked: String) = locked.reversed()
    }

    private var hasBranch = false
    private var uploads = 201
    private var issues = 200
    private val server = StandIn { a ->
        when {
            a.method == "GET" && "/issues?" in a.path && (a.headers["authorization"] ?: "Bearer $key") == "Bearer $key" -> Answer(issues, """[{"number":9,"user":{"login":"me"},"state":"closed","state_reason":"completed","created_at":"2026-12-22T07:06:09Z","body":"- hi"}]""")
            a.headers["authorization"] != "Bearer $key" -> Answer(401)
            a.path == "/user" -> Answer(200, """{"login":"me"}""")
            a.path.endsWith("/git/ref/heads/feedback-pictures") -> if (hasBranch) Answer(200, "{}") else Answer(404)
            a.path.endsWith("/git/trees") || a.path.endsWith("/git/commits") -> Answer(201, """{"sha":"abc"}""")
            a.path.endsWith("/git/refs") -> { hasBranch = true; Answer(201, "{}") }
            "/contents/" in a.path -> Answer(uploads, "{}")
            a.path == "/repos/me/repo/issues" -> Answer(201, """{"number":9,"html_url":"https://github.com/me/repo/issues/9"}""")
            else -> Answer(500)
        }
    }
    private val sender = GitHubSender(app, "me/repo", Backwards, server.url)
    private val file = File(app.cacheDir, "5.jpg").apply { writeText("picture") }
    private val note = FeedbackEntry(1, 1_766_000_000_000, "Look at this", false, null, "Home", "0.1.140", pictures = listOf("5.jpg"))

    @After
    fun close() = server.close()

    private fun asked(method: String) = server.asked.filter { it.method == method }.map { it.path.removePrefix("/repos/me/repo") }

    @Test
    fun picturesGoFirstAndTheIssuePointsAtThem() = runBlocking {
        assertNull(sender.connect(" $key "))
        assertEquals("me", sender.login.value)
        assertEquals(GitHubSender.Sent.Done("https://github.com/me/repo/issues/9", 9), sender.send(listOf(note)) { file })
        assertEquals(listOf("/git/trees", "/git/commits", "/git/refs", "/issues"), asked("POST"))
        val put = server.asked.single { it.method == "PUT" }
        assertEquals("/repos/me/repo/contents/5.jpg", put.path)
        assertEquals("never on the code's branch", "feedback-pictures", JSONObject(put.body).getString("branch"))
        val body = JSONObject(server.asked.last().body).getString("body")
        assertTrue(body, "https://github.com/me/repo/blob/feedback-pictures/5.jpg?raw=true" in body && "Look at this" in body)
        // The branch is there now, and a picture from a try that broke off counts as sent.
        uploads = 422
        assertTrue(sender.send(listOf(note)) { file } is GitHubSender.Sent.Done)
        assertEquals("only the issue this time", 5, asked("POST").size)
    }

    @Test
    fun issuesAreReadWithTheKeyWhenThereIsOne() = runBlocking {
        assertEquals(listOf(9), sender.issues().map { it.number })
        assertNull("no key, none sent", server.asked.last().headers["authorization"])
        sender.connect(key)
        assertTrue(sender.issues().single().solved)
        assertEquals("Bearer $key", server.asked.last().headers["authorization"])
        issues = 403
        assertTrue("too many asks: nothing is decided", sender.issues().isEmpty())
    }

    @Test
    fun nothingIsPostedWhenAPictureDoesntGetThere() = runBlocking {
        sender.connect(key)
        uploads = 403
        val r = sender.send(listOf(note)) { file } as GitHubSender.Sent.Problem
        assertTrue(r.text, "Contents and Issues" in r.text)
        assertFalse("/issues" in asked("POST"))
        // A picture that's gone from the phone is left out, and the note still goes.
        assertTrue(sender.send(listOf(note)) { File("nowhere") } is GitHubSender.Sent.Done)
    }

    @Test
    fun theKeyIsCheckedLockedAndForgotten() = runBlocking {
        assertTrue("whole thing" in sender.connect("hello")!!)
        assertTrue("doesn't know" in sender.connect("github_pat_" + "b".repeat(40))!!)
        assertNull(sender.login.value)
        sender.connect(key)
        val stored = app.getSharedPreferences("github", 0).all.values.joinToString()
        assertFalse(key in stored)
        sender.disconnect()
        assertTrue(app.getSharedPreferences("github", 0).all.isEmpty())
        assertTrue(sender.send(listOf(note)) { file } is GitHubSender.Sent.Problem)
    }

    @Test
    fun picturesAreCopiedInAndTidiedAway() = runBlocking {
        val pictures = FeedbackPictures(app)
        val big = File(app.cacheDir, "big.png").apply { outputStream().use { Bitmap.createBitmap(1000, 4000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 90, it) } }
        val a = pictures.keep(Uri.fromFile(big))!!
        val b = pictures.keep(Uri.fromFile(big))!!
        assertNotEquals(a, b)
        assertTrue(FeedbackFormat.PICTURE.matches(a))
        assertEquals(2400, pictures.read(a, 9000)!!.height)
        assertNull(pictures.keep(Uri.fromFile(File("nowhere.png"))))
        val later = System.currentTimeMillis() + 2 * 24 * 60 * 60_000L
        pictures.tidy(emptySet())
        assertTrue("a new one may be for a note you're still writing", pictures.file(b).exists())
        pictures.tidy(setOf(a), later)
        assertTrue(pictures.file(a).exists())
        assertFalse(pictures.file(b).exists())
    }
}
