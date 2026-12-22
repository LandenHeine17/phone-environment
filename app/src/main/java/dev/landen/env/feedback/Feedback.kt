package dev.landen.env.feedback

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One piece of feedback you said or typed, with where you were when you gave it. */
data class FeedbackEntry(
    val id: Long,
    val time: Long,
    val text: String,
    /** True when it came from the mic. */
    val spoken: Boolean,
    /** The mode that was on. */
    val mode: String?,
    /** The screen you came from ("Home", "Feed", ...). */
    val screen: String?,
    val appVersion: String,
    /** When it went into a GitHub issue, if it did. */
    val sentAt: Long? = null,
)

/** Plain text and JSON for feedback. Pure, so it's unit tested. */
object FeedbackFormat {
    const val MAX_TEXT = 4_000

    /** GitHub's new-issue page takes the text in the address; long addresses get cut off, so stay well under the limit. */
    const val MAX_URL = 7_500

    fun toJson(e: FeedbackEntry): JSONObject = JSONObject()
        .put("id", e.id)
        .put("time", e.time)
        .put("text", e.text)
        .put("spoken", e.spoken)
        .put("mode", e.mode ?: JSONObject.NULL)
        .put("screen", e.screen ?: JSONObject.NULL)
        .put("version", e.appVersion)
        .put("sentAt", e.sentAt ?: JSONObject.NULL)

    fun fromJson(o: JSONObject): FeedbackEntry? = runCatching {
        val text = o.getString("text").take(MAX_TEXT)
        if (text.isBlank()) return null
        FeedbackEntry(
            id = o.getLong("id"),
            time = o.getLong("time"),
            text = text,
            spoken = o.optBoolean("spoken", false),
            mode = o.optStringOrNull("mode"),
            screen = o.optStringOrNull("screen"),
            appVersion = o.optString("version", "?"),
            sentAt = if (o.isNull("sentAt") || !o.has("sentAt")) null else o.getLong("sentAt"),
        )
    }.getOrNull()

    fun encode(list: List<FeedbackEntry>): String = JSONArray().apply { list.forEach { put(toJson(it)) } }.toString()

    fun decode(s: String?): List<FeedbackEntry> = runCatching {
        val arr = JSONArray(s ?: return emptyList())
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { fromJson(it) } }
    }.getOrDefault(emptyList())

    private fun JSONObject.optStringOrNull(key: String): String? = if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }

    private val stamp = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

    fun context(e: FeedbackEntry, zone: ZoneId = ZoneId.systemDefault()): String = listOfNotNull(
        Instant.ofEpochMilli(e.time).atZone(zone).format(stamp),
        e.screen?.let { "from $it" },
        e.mode?.let { "$it mode" },
        "v${e.appVersion}",
        if (e.spoken) "spoken" else null,
    ).joinToString(" · ")

    /** Everything as plain text, for Copy all and Share. */
    fun toText(list: List<FeedbackEntry>, zone: ZoneId = ZoneId.systemDefault()): String =
        list.joinToString("\n\n") { e -> "- ${e.text.trim()}\n  (${context(e, zone)})" }

    /** Markdown body for a GitHub issue. */
    fun issueBody(list: List<FeedbackEntry>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("Feedback saved on the phone with Phone Env.\n\n")
        list.forEach { e ->
            append("- ").append(e.text.trim().replace("\n", "\n  ")).append('\n')
            append("  <sub>").append(context(e, zone)).append("</sub>\n")
        }
    }

    fun issueTitle(list: List<FeedbackEntry>): String = when (list.size) {
        0 -> "Feedback"
        1 -> "Feedback: " + list[0].text.trim().lineSequence().first().take(60)
        else -> "Feedback (${list.size} notes)"
    }

    /**
     * A prefilled "new issue" address for the repo. Takes as many notes as fit in the address,
     * oldest first; returns the address and how many notes made it in.
     */
    fun issueUrl(repo: String, list: List<FeedbackEntry>, zone: ZoneId = ZoneId.systemDefault()): Pair<String, Int> {
        var count = list.size
        while (count > 0) {
            val part = list.take(count)
            val url = buildUrl(repo, issueTitle(part), issueBody(part, zone))
            if (url.length <= MAX_URL) return url to count
            count--
        }
        // Even one note is too long: cut its text down.
        val one = list.firstOrNull() ?: return buildUrl(repo, "Feedback", "") to 0
        var text = one.text
        while (text.length > 50) {
            text = text.take(text.length * 3 / 4)
            val cut = one.copy(text = "$text…")
            val url = buildUrl(repo, issueTitle(listOf(cut)), issueBody(listOf(cut), zone))
            if (url.length <= MAX_URL) return url to 1
        }
        return buildUrl(repo, issueTitle(listOf(one)), "") to 1
    }

    /**
     * Which notes already sit in one of the repo's issues. A note counts as sent when its text
     * (case, spacing and punctuation ignored) appears in an issue body. Cut-down notes match on
     * their first 60 characters.
     */
    fun sentIn(entries: List<FeedbackEntry>, issueBodies: List<String>): Set<Long> {
        if (issueBodies.isEmpty()) return emptySet()
        val bodies = issueBodies.map { norm(it) }
        return entries.filter { e ->
            val t = norm(e.text)
            if (t.length < 4) return@filter false
            val probe = if (t.length > 60) t.take(60) else t
            bodies.any { it.contains(probe) }
        }.map { it.id }.toSet()
    }

    private fun norm(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

    private fun buildUrl(repo: String, title: String, body: String): String =
        "https://github.com/$repo/issues/new?title=${enc(title)}&body=${enc(body)}"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
