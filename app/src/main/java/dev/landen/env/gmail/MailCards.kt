package dev.landen.env.gmail

import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.Promo

/**
 * How an email from the inbox becomes a card in the Feed: it's written up as the notification Gmail
 * would have posted, so everything that works on those (sorting, your rules, hiding, to-dos, taking
 * sign-in codes out) works on it too. One card per conversation. When Gmail also posts a notification
 * about the same email, the two share a card. Pure, tested.
 */
object MailCards {
    private const val KEY = "gmail|"
    private const val PREVIEW = 600

    /** The key its write-up has, to know it again. */
    fun key(id: String) = KEY + id

    fun isMail(c: Captured) = c.key.startsWith(KEY)

    /** Every card made here starts with this; the conversation follows. */
    const val THREADS = "${GmailClient.GMAIL_PACKAGE}|m:"

    fun threadKey(thread: String) = THREADS + thread

    fun captured(m: MailItem, now: Long): Captured {
        val text = m.body.ifBlank { m.snippet }.replace(Regex("\\s+"), " ").trim().take(PREVIEW)
        return Captured(
            packageName = GmailClient.GMAIL_PACKAGE,
            appLabel = "Gmail",
            key = key(m.id),
            postTime = m.time.takeIf { it > 0 } ?: now,
            groupKey = m.thread,
            // The mail is only kept in part here, and what gives an ad away is often at its end.
            category = if (Promo.isAdMail(m.subject, m.body.ifBlank { m.snippet })) Promo.CATEGORY else "email",
            title = m.from,
            text = m.subject,
            bigText = "${m.subject}\n$text".trim(),
        )
    }

    /** Google already keeps most promotions out of the inbox's main tab. The rest was spotted when the whole mail was there. */
    fun isAd(c: Captured) = c.category == Promo.CATEGORY || Promo.looksLikeAd(c.text.orEmpty())

    /** The same email, once from Gmail's notification and once from the inbox. */
    fun same(senderA: String?, subjectA: String, timeA: Long, senderB: String?, subjectB: String, timeB: Long): Boolean =
        plain(senderA.orEmpty()) == plain(senderB.orEmpty()) && plain(subjectA) == plain(subjectB) && kotlin.math.abs(timeA - timeB) < CLOSE

    private fun plain(s: String) = s.lowercase().replace(REPLY, "").filter { it.isLetterOrDigit() }

    private val REPLY = Regex("^\\s*((re|fwd?)\\s*:\\s*)+")

    /** A notification can come long after the mail (the phone was off), but not days. */
    const val CLOSE = 12 * 60 * 60_000L
}
