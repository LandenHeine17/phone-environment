package dev.landen.env.gmail

import org.json.JSONObject
import java.util.Base64

/**
 * The readable text of one Gmail message (Gmail API, format=full), for calendar ideas: the plain
 * text part when there is one, otherwise the HTML part with the tags taken out. Kept in memory
 * only, never saved or logged. Plain Kotlin, tested.
 */
object MailBody {
    const val MAX = 4_000

    /** One message as Gmail gives it (format=full). */
    fun mail(messageJson: String): MailItem {
        val m = JSONObject(messageJson)
        val headers = m.optJSONObject("payload")?.optJSONArray("headers")
        fun header(name: String) = headers?.let { h ->
            (0 until h.length()).map { h.getJSONObject(it) }.firstOrNull { it.optString("name").equals(name, ignoreCase = true) }?.optString("value")
        }.orEmpty().trim()
        val id = m.getString("id")
        return MailItem(
            id = id,
            from = GmailClient.displayName(header("From")).ifBlank { "Unknown sender" },
            subject = header("Subject").ifBlank { "(no subject)" },
            time = m.optString("internalDate").toLongOrNull() ?: 0L,
            snippet = stripHtml(m.optString("snippet")).trim(),
            body = text(messageJson),
            thread = m.optString("threadId").ifBlank { id },
        )
    }

    fun text(messageJson: String): String = runCatching {
        val payload = JSONObject(messageJson).optJSONObject("payload") ?: return ""
        val plain = find(payload, "text/plain")
        val out = plain?.let(::decode) ?: find(payload, "text/html")?.let(::decode)?.let(::stripHtml) ?: ""
        tidy(out).take(MAX)
    }.getOrDefault("")

    /** The first part with [mime], searching nested multipart parts in order. */
    private fun find(part: JSONObject, mime: String): JSONObject? {
        if (part.optString("mimeType").equals(mime, ignoreCase = true) && part.optJSONObject("body")?.optString("data").orEmpty().isNotEmpty()) return part
        val parts = part.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            // Attachments aren't the message.
            if (p.optString("filename").isNotEmpty()) continue
            find(p, mime)?.let { return it }
        }
        return null
    }

    private fun decode(part: JSONObject): String? {
        val data = part.optJSONObject("body")?.optString("data").orEmpty()
        if (data.isEmpty()) return null
        return runCatching { String(Base64.getUrlDecoder().decode(data.trimEnd('=').replace('+', '-').replace('/', '_')), Charsets.UTF_8) }.getOrNull()
    }

    fun stripHtml(html: String): String = html
        .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>|</tr>|</h[1-6]>"), "\n")
        .replace(Regex("(?s)<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&rsquo;", "\u2019").replace("&lsquo;", "\u2018")

    /** One space between words, at most one empty line, and quoted replies ("On Mon, ... wrote:") cut off. */
    private fun tidy(s: String): String {
        val lines = s.replace("\r", "").lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
        val kept = ArrayList<String>()
        for (l in lines) {
            if (l.startsWith(">") || Regex("^On .{4,80} wrote:$").matches(l)) break
            if (l.isEmpty() && (kept.isEmpty() || kept.last().isEmpty())) continue
            kept += l
        }
        return kept.joinToString("\n").trim()
    }
}
