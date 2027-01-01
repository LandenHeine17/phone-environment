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
        assertEquals(setOf(1L, 3L), FeedbackFormat.sentIn(listOf(a, b, long), listOf(issue(1, body))))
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
        assertEquals(setOf(7L), FeedbackFormat.sentIn(listOf(only, only.copy(id = 8, pictures = listOf("19.jpg"))), listOf(issue(1, body))))
    }

    private fun issue(number: Int, body: String, solved: Boolean = false, at: Long = Long.MAX_VALUE) = FeedbackIssue(number, body, solved, at)
    private fun body(vararg e: FeedbackEntry) = FeedbackFormat.issueBody(e.toList(), zone).replace("\n", "\r\n")

    @Test
    fun aNoteLeavesOnceItsIssueIsSolved() {
        val sent = a.copy(sentAt = 9)
        val both = body(sent, b)
        assertEquals("still open", emptySet<Long>(), FeedbackFormat.solved(listOf(sent, b), listOf(issue(1, both))))
        assertEquals(setOf(1L, 2L), FeedbackFormat.solved(listOf(sent, b), listOf(issue(1, both, solved = true))))
        assertEquals("one that isn't sent stays", setOf(2L), FeedbackFormat.solved(listOf(a, b), listOf(issue(1, both, solved = true))))
        assertEquals("it's in an open one too", setOf(2L), FeedbackFormat.solved(listOf(sent, b), listOf(issue(1, both, solved = true), issue(2, body(sent)))))
        assertEquals("nothing read, nothing decided", emptySet<Long>(), FeedbackFormat.solved(listOf(sent, b), emptyList()))
    }

    @Test
    fun whenItIsntCertainANoteStays() {
        val long = a.copy(text = "The mic button " + "does nothing ".repeat(20), sentAt = 9)
        val cut = body(long.copy(text = long.text.take(100) + "…"))
        assertEquals("only part of it is there", emptySet<Long>(), FeedbackFormat.solved(listOf(long), listOf(issue(1, cut, solved = true))))
        assertEquals("unless this app made that issue", setOf(1L), FeedbackFormat.solved(listOf(long.copy(issue = 1)), listOf(issue(1, cut, solved = true))))
        val sent = a.copy(sentAt = 9)
        assertEquals("the issue is older than the note", emptySet<Long>(), FeedbackFormat.solved(listOf(sent), listOf(issue(1, body(sent), solved = true, at = a.time - 3_600_000))))
        assertEquals("only inside a longer one", emptySet<Long>(), FeedbackFormat.solved(listOf(sent), listOf(issue(1, body(sent.copy(text = a.text + " on my phone")), solved = true))))
        val picture = sent.copy(pictures = listOf("17.jpg"))
        assertEquals("its picture never got there", emptySet<Long>(), FeedbackFormat.solved(listOf(picture), listOf(issue(1, body(picture), solved = true))))
        assertEquals("it went into number 2", emptySet<Long>(), FeedbackFormat.solved(listOf(sent.copy(issue = 2)), listOf(issue(1, body(sent), solved = true))))
    }

    @Test
    fun theSameWordsLaterAreANewNote() {
        val old = issue(1, body(a), solved = true, at = a.time + 1_000)
        val again = a.copy(id = 9, time = a.time + 86_400_000)
        assertEquals(setOf(1L), FeedbackFormat.sentIn(listOf(a, again), listOf(old)))
        assertEquals(listOf(again.copy(issue = 4)), FeedbackFormat.decode(FeedbackFormat.encode(listOf(again.copy(issue = 4)))))
    }

    @Test
    fun onlyTheOwnersIssuesCount() {
        fun json(who: String, state: String, reason: String?) = org.json.JSONObject(
            """{"number":3,"user":{"login":"$who"},"state":"$state","state_reason":${reason?.let { "\"$it\"" }},"created_at":"2026-12-22T07:06:09Z","body":"- hi"}""",
        )
        assertNull(FeedbackIssues.issue(json("stranger", "closed", "completed"), "me"))
        assertTrue(FeedbackIssues.issue(json("Me", "closed", "completed"), "me")!!.solved)
        assertTrue(!FeedbackIssues.issue(json("me", "closed", "not_planned"), "me")!!.solved)
        assertTrue(!FeedbackIssues.issue(json("me", "open", null), "me")!!.solved)
    }
}
