package dev.landen.env.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.time.ZoneId

class FeedbackFormatTest {
    private val zone = ZoneId.of("America/Chicago")
    private val a = FeedbackEntry(1, 1_766_000_000_000, "Mode chip is too small", spoken = false, mode = "Class", screen = "Home", appVersion = "0.1.11")
    private val b = FeedbackEntry(2, 1_766_000_100_000, "Feed handle\nis great", spoken = true, mode = null, screen = "Feed", appVersion = "0.1.11", sentAt = 5L)

    @Test
    fun jsonRoundTrips() {
        val back = FeedbackFormat.decode(FeedbackFormat.encode(listOf(a, b)))
        assertEquals(listOf(a, b), back)
    }

    @Test
    fun badJsonIsEmpty() {
        assertEquals(emptyList<FeedbackEntry>(), FeedbackFormat.decode("nope"))
        assertEquals(emptyList<FeedbackEntry>(), FeedbackFormat.decode(null))
        assertEquals(emptyList<FeedbackEntry>(), FeedbackFormat.decode("[{\"id\":1,\"time\":2,\"text\":\"  \"}]"))
    }

    @Test
    fun contextLine() {
        val line = FeedbackFormat.context(a, zone)
        assertTrue(line, line.contains("from Home"))
        assertTrue(line, line.contains("Class mode"))
        assertTrue(line, line.contains("v0.1.11"))
        assertTrue(FeedbackFormat.context(b, zone).endsWith("spoken"))
    }

    @Test
    fun titles() {
        assertEquals("Feedback: Mode chip is too small", FeedbackFormat.issueTitle(listOf(a)))
        assertEquals("Feedback (2 notes)", FeedbackFormat.issueTitle(listOf(a, b)))
    }

    @Test
    fun issueUrlHasEverythingWhenShort() {
        val (url, count) = FeedbackFormat.issueUrl("me/repo", listOf(a, b), zone)
        assertEquals(2, count)
        assertTrue(url.startsWith("https://github.com/me/repo/issues/new?title="))
        val body = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")
        assertTrue(body.contains("Mode chip is too small"))
        assertTrue(body.contains("Feed handle\n  is great"))
        assertTrue(!url.contains("+"))
    }

    @Test
    fun issueUrlStaysShort() {
        val many = (1..60).map { a.copy(id = it.toLong(), text = "Note $it " + "x".repeat(300)) }
        val (url, count) = FeedbackFormat.issueUrl("me/repo", many, zone)
        assertTrue(url.length <= FeedbackFormat.MAX_URL)
        assertTrue(count in 1 until 60)
        val huge = a.copy(text = "y".repeat(FeedbackFormat.MAX_TEXT))
        val (u2, c2) = FeedbackFormat.issueUrl("me/repo", listOf(huge), zone)
        assertTrue(u2.length <= FeedbackFormat.MAX_URL)
        assertEquals(1, c2)
    }

    @Test
    fun missingOptionalFields() {
        val e = FeedbackFormat.fromJson(org.json.JSONObject("{\"id\":3,\"time\":4,\"text\":\"hi\"}"))!!
        assertNull(e.mode)
        assertNull(e.sentAt)
        assertEquals("?", e.appVersion)
    }

    @Test
    fun notesAlreadyInAnIssueCountAsSent() {
        val a = FeedbackEntry(1, 1, "Can we make it so I can choose an album?", true, null, "Home", "0.1.36")
        val b = FeedbackEntry(2, 2, "Brand new note", false, null, "Home", "0.1.44")
        val long = FeedbackEntry(3, 3, "x".repeat(10) + " a very long spoken note that goes on and on about the review tab and what it shows", true, null, null, "0.1.44")
        val body = FeedbackFormat.issueBody(listOf(a, long), ZoneId.of("America/Chicago"))
        assertEquals(setOf(1L, 3L), FeedbackFormat.sentIn(listOf(a, b, long), listOf(body)))
        assertEquals(emptySet<Long>(), FeedbackFormat.sentIn(listOf(a, b), emptyList()))
    }

    @Test
    fun picturesComeAlong() {
        val p = a.copy(pictures = listOf("17.jpg", "18.jpg"))
        assertEquals(listOf(p), FeedbackFormat.decode(FeedbackFormat.encode(listOf(p))))
        assertTrue(FeedbackFormat.context(p, zone).endsWith("2 pictures"))
        assertTrue("a backup can't point at other files", FeedbackFormat.fromJson(org.json.JSONObject("""{"id":1,"time":2,"text":"x","pictures":["../../key.jpg","a/b.jpg"]}"""))!!.pictures.isEmpty())
        assertTrue("without a link they're only counted", "17.jpg" !in FeedbackFormat.issueBody(listOf(p), zone))
        val only = p.copy(id = 7, text = FeedbackFormat.ONLY_PICTURE)
        val body = FeedbackFormat.issueBody(listOf(only), zone) { "https://x/$it" }
        assertEquals(setOf(7L), FeedbackFormat.sentIn(listOf(only, only.copy(id = 8, pictures = listOf("19.jpg"))), listOf(body)))
    }
}
