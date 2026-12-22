package dev.landen.env.gmail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class MailBodyTest {
    private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())

    @Test
    fun plainTextWinsAndQuotedRepliesAreCut() {
        val json = """{"payload":{"mimeType":"multipart/alternative","parts":[
            {"mimeType":"text/plain","filename":"","body":{"data":"${b64("Hi all,\n\nFLL Team Meeting this Sunday at 2pm.\n\nOn Mon, Dec 14, 2026 at 3:00 PM Lori wrote:\n> old stuff")}"}},
            {"mimeType":"text/html","filename":"","body":{"data":"${b64("<p>ignored</p>")}"}}]}}"""
        assertEquals("Hi all,\n\nFLL Team Meeting this Sunday at 2pm.", MailBody.text(json))
    }

    @Test
    fun htmlOnlyMailLosesItsTags() {
        val html = "<html><head><style>p{color:red}</style></head><body><p>Workday&nbsp;Saturday 10am</p><div>at Nebraska Hall &amp; more</div><script>x()</script></body></html>"
        val json = """{"payload":{"mimeType":"multipart/mixed","parts":[{"mimeType":"multipart/alternative","parts":[{"mimeType":"text/html","filename":"","body":{"data":"${b64(html)}"}}]},
            {"mimeType":"text/plain","filename":"agenda.txt","body":{"attachmentId":"a1"}}]}}"""
        val t = MailBody.text(json)
        assertTrue(t, t.contains("Workday Saturday 10am"))
        assertTrue(t.contains("at Nebraska Hall & more"))
        assertFalse(t.contains("color"))
        assertFalse(t.contains("x()"))
    }

    @Test
    fun junkGivesNothingAndLongMailIsCapped() {
        assertEquals("", MailBody.text("not json"))
        assertEquals("", MailBody.text("{}"))
        val long = """{"payload":{"mimeType":"text/plain","body":{"data":"${b64("word ".repeat(5_000))}"}}}"""
        assertEquals(MailBody.MAX, MailBody.text(long).length)
    }
}
