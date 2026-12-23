package dev.landen.env.notifications.model

/**
 * An app talking about itself: "Updating messages…", "Syncing", "WhatsApp is running in the background".
 * These arrive looking just like a message (a title and maybe a line of text), so without this check
 * the title would be taken for a person's name.
 *
 * Careful on purpose: the title AND the text both have to be the app's own words, so "Alex: updating my
 * resume" stays a message from Alex. Anything with real chat messages in it is never a status note.
 */
object StatusNote {
    private const val WORK =
        "updating|syncing|synchroni[sz]ing|checking|loading|fetching|getting|retrieving|refreshing|connecting|reconnecting|sending|" +
            "uploading|downloading|backing up|restoring|preparing|processing|saving|importing|exporting|finishing|installing|optimi[sz]ing|" +
            "scanning|searching|waiting|starting|receiving|copying|posting|looking for"

    private const val THINGS =
        "messages?|chats?|conversations?|snaps?|data|e?mails?|media|photos?|videos?|files?|app|apps|network|internet|server|contacts?|" +
            "notifications?|updates?|account|connection|content|stories|story|calendar|backup|up"

    /** "Updating messages…", "Syncing", "Checking for new messages", "Sending 2 photos (40%)". */
    private val busy = Regex("(?i)^(?:please wait[,.:]?\\s+|still\\s+|currently\\s+|now\\s+)?(?:$WORK)\\b(.{0,60})$")
    private val named = Regex("(?i)\\b(?:$THINGS)\\b")

    /** "Snapchat is running", "Running in the background", "Tap for more information or to stop the app". */
    private val background = Regex(
        "(?i)^(?:.{0,40}\\bis )?running(?: in (?:the )?background)?[.…]*$|\\brunning in (?:the )?background\\b|" +
            "\\bdoing work in the background\\b|^tap for more info(?:rmation)?\\b",
    )

    fun isBusy(s: String): Boolean {
        val t = s.trim()
        val rest = busy.find(t)?.groupValues?.get(1) ?: return false
        val tail = rest.trim()
        return tail.isEmpty() || tail.endsWith("…") || tail.endsWith("...") || tail.all { !it.isLetter() } || named.containsMatchIn(tail)
    }

    private fun isStatus(s: String) = isBusy(s) || background.containsMatchIn(s.trim())

    /** The status itself, or null when this reads like anything else. */
    fun find(title: String?, text: String?, appLabel: String?): String? {
        val t = title?.trim().orEmpty()
        val x = text?.trim().orEmpty()
        fun own(s: String) = s.isEmpty() || s.equals(appLabel?.trim(), ignoreCase = true) || isStatus(s)
        if (!own(t) || !own(x)) return null
        return listOf(t, x).firstOrNull { it.isNotEmpty() && isStatus(it) }
    }

    fun find(c: Captured): String? {
        if (c.messages.isNotEmpty() || !c.shortcutId.isNullOrBlank() || c.actions.any { it.hasRemoteInput }) return null
        return find(c.title, c.bigText ?: c.text ?: c.textLines.lastOrNull(), c.label)
    }

    /** One Feed card per app for these, kept apart from its chats. */
    const val BATCH = "status"

    /**
     * For a card already in the Feed. Cards saved before this check existed can still have the status
     * as their title, with "New chat from Updating messages…" as the text.
     */
    fun ofCard(threadKey: String, title: String, preview: String, appLabel: String): String? {
        if (threadKey.contains("|c:")) return null
        val text = preview.takeUnless { it == "New chat from $title" || it == "New snap from $title" }
        return find(title, text, appLabel) ?: title.takeIf { threadKey.endsWith("|b:$BATCH") }
    }
}
