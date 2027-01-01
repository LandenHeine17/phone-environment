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
    /** That issue's number, when this app made it. */
    val issue: Int? = null,
    /** Pictures that go with it, by file name (see [FeedbackPictures]). */
    val pictures: List<String> = emptyList(),
)

/** Plain text and JSON for feedback. Pure, so it's unit tested. */
object FeedbackFormat {
    const val MAX_TEXT = 4_000

    /** GitHub's new-issue page takes the text in the address; long addresses get cut off, so stay well under the limit. */
    const val MAX_URL = 7_500

    const val MAX_PICTURES = 6
    val PICTURE = Regex("[0-9a-z-]{1,40}\\.jpg")

    /** What a note says when it's only a picture. */
    const val ONLY_PICTURE = "See the picture."

    fun toJson(e: FeedbackEntry): JSONObject = JSONObject()
        .put("id", e.id)
        .put("time", e.time)
        .put("text", e.text)
        .put("spoken", e.spoken)
        .put("mode", e.mode ?: JSONObject.NULL)
        .put("screen", e.screen ?: JSONObject.NULL)
        .put("version", e.appVersion)
        .put("sentAt", e.sentAt ?: JSONObject.NULL)
        .put("issue", e.issue ?: JSONObject.NULL)
        .put("pictures", JSONArray(e.pictures))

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
            issue = o.optInt("issue", 0).takeIf { it > 0 },
            // A backup file can say anything, so only names this app makes.
            pictures = o.optJSONArray("pictures")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { PICTURE.matches(it) } }.orEmpty().take(MAX_PICTURES),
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
        pictureCount(e.pictures.size),
    ).joinToString(" · ")

    /** Everything as plain text, for Copy all and Share. */
    fun toText(list: List<FeedbackEntry>, zone: ZoneId = ZoneId.systemDefault()): String =
        list.joinToString("\n\n") { e -> "- ${e.text.trim()}\n  (${context(e, zone)})" }

    fun pictureCount(n: Int): String? = when (n) { 0 -> null; 1 -> "1 picture"; else -> "$n pictures" }

    /** Markdown body for a GitHub issue. [link] gives a picture's address once it's up there; without it they're only counted. */
    fun issueBody(list: List<FeedbackEntry>, zone: ZoneId = ZoneId.systemDefault(), link: ((String) -> String)? = null): String = buildString {
        append("Feedback saved on the phone with Phone Env.\n\n")
        list.forEach { e ->
            append("- ").append(e.text.trim().replace("\n", "\n  ")).append('\n')
            append("  <sub>").append(context(e, zone)).append("</sub>\n")
            if (link != null) e.pictures.forEach { append("\n  <img src=\"").append(link(it)).append("\" width=\"300\">\n") }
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
     * (case, spacing and punctuation ignored) appears in the body of an issue made after it: saying the same
     * thing again later is a new note. Cut-down notes match on their first 60 characters.
     */
    fun sentIn(entries: List<FeedbackEntry>, issues: List<FeedbackIssue>): Set<Long> {
        val bodies = issues.map { it to norm(it.body) }
        return entries.filter { e ->
            val later = bodies.filter { (i, _) -> after(i, e) }
            if (e.pictures.any { p -> later.any { (i, _) -> p in i.body } }) return@filter true
            // Many notes can say only this.
            if (e.text == ONLY_PICTURE) return@filter false
            val t = norm(e.text)
            if (t.length < 4) return@filter false
            val probe = if (t.length > 60) t.take(60) else t
            later.any { (_, body) -> probe in body }
        }.map { it.id }.toSet()
    }

    /**
     * Sent notes that can go, because every issue they're in is solved. Only when that's certain: the issue
     * this app made for it, or one made after it that has the whole note, its pictures included.
     */
    fun solved(entries: List<FeedbackEntry>, issues: List<FeedbackIssue>): Set<Long> {
        val inside = issues.associateWith { notesIn(it.body) }
        return entries.filter { e ->
            if (e.sentAt == null) return@filter false
            val t = norm(e.text)
            val holds = issues.filter { i ->
                i.number == e.issue || after(i, e) && if (e.pictures.isNotEmpty()) e.pictures.all { it in i.body }
                else t.length >= 4 && e.text != ONLY_PICTURE && t in inside.getValue(i)
            }
            // Part of it in an issue that's still open is enough to stay.
            val probe = t.take(60)
            val open = e.text != ONLY_PICTURE && issues.any { i -> !i.solved && after(i, e) && probe.length >= 4 && probe in norm(i.body) }
            holds.isNotEmpty() && holds.all { it.solved } && !open && (e.issue == null || holds.any { it.number == e.issue })
        }.map { it.id }.toSet()
    }

    /** The phone's clock and GitHub's can be a few minutes apart. */
    private fun after(i: FeedbackIssue, e: FeedbackEntry) = i.createdAt >= e.time - 5 * 60_000L

    /** The notes in an [issueBody], each in full. */
    private fun notesIn(body: String): Set<String> {
        val out = HashSet<String>()
        var now: StringBuilder? = null
        for (line in body.lines()) when {
            line.startsWith("- ") -> now = StringBuilder(line.drop(2))
            line.trimStart().startsWith("<sub>") -> { now?.let { out += norm(it.toString()) }; now = null }
            else -> now?.append('\n')?.append(line)
        }
        return out
    }

    private fun norm(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

    private fun buildUrl(repo: String, title: String, body: String): String =
        "https://github.com/$repo/issues/new?title=${enc(title)}&body=${enc(body)}"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
