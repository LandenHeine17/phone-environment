package dev.landen.env.notifications.model

/** The parts of a Feed card the hold menu needs. */
data class LearnCard(
    val packageName: String,
    val appLabel: String,
    val threadKey: String,
    val title: String,
    val preview: String,
    val sender: String?,
    val isConversation: Boolean,
    val isGroup: Boolean,
    /** Its preview is hidden (a quiet app), so its words aren't offered. */
    val quiet: Boolean = false,
)

/** One line under a choice in the hold menu: which notifications it's about, and what else that touches. */
data class LearnChoice(
    val scope: LearnScope,
    val title: String,
    val detail: String,
    val keywords: List<String> = emptyList(),
    val sender: String? = null,
    val notMessages: Boolean = false,
)

/**
 * What the hold menu offers for a card. Short on purpose: at most three choices, the narrowest first,
 * each saying in plain words what it would catch.
 */
object LearnChoices {
    enum class Kind { Status, Chat, App }

    private val email = setOf("com.microsoft.office.outlook", "com.google.android.gm")

    /** "Alex updated their location": news about someone, not something they wrote. */
    private val aboutSomeone = Regex(
        "(?i)\\b(updated|(?:is|are|started|stopped) sharing|shared (?:a|their|his|her)|sharing (?:their|his|her)|started (?:a|an|their)|joined|added you|" +
            "liked|loved|reacted|viewed|watched|took a screenshot|screenshotted|location|posted|is typing|invited you|mentioned you|tagged you|(?:is|went) live)\\b",
    )

    fun kind(c: LearnCard): Kind = when {
        status(c) != null -> Kind.Status
        c.isConversation -> Kind.Chat
        else -> Kind.App
    }

    private fun status(c: LearnCard) = StatusNote.ofCard(c.threadKey, c.title, c.preview, c.appLabel)

    /** The things you can do, in the order they're shown. */
    fun actions(c: LearnCard): List<LearnAction> = when (kind(c)) {
        // Already folded into Noise, and nobody needs one at the top.
        Kind.Status -> listOf(LearnAction.Hide, LearnAction.Persistent)
        Kind.Chat -> listOf(LearnAction.Hide, LearnAction.Quiet, LearnAction.Important)
        Kind.App -> listOf(LearnAction.Hide, LearnAction.Persistent, LearnAction.Quiet, LearnAction.Important)
    }

    fun forCard(c: LearnCard): List<LearnChoice> = when (kind(c)) {
        Kind.Status -> forStatus(c)
        Kind.Chat -> forChat(c)
        Kind.App -> forApp(c)
    }

    private fun forStatus(c: LearnCard): List<LearnChoice> {
        val status = status(c) ?: return emptyList()
        val words = LearnText.keywords(status, listOf(c.appLabel), max = 4)
        return listOfNotNull(
            LearnChoice(
                LearnScope.Kind, "Just \u201C$status\u201D", "Only when ${c.appLabel} says this about itself. Messages from people aren't touched.",
                keywords = words, notMessages = true,
            ).takeIf { words.isNotEmpty() },
            LearnChoice(
                LearnScope.Status, "Every ${c.appLabel} status note", "Updating, syncing, sending and so on. Messages from people aren't touched.",
                keywords = words, notMessages = true,
            ),
        )
    }

    private fun forChat(c: LearnCard): List<LearnChoice> {
        val who = (if (c.isGroup) c.title else c.sender ?: c.title).trim()
        val words = if (c.quiet) emptyList() else LearnText.keywords(c.preview, listOf(c.sender, c.title, c.appLabel), max = 3)
        val news = aboutSomeone.containsMatchIn(c.preview) && words.any { it !in LearnText.MESSAGE_WORDS }
        val kind = LearnChoice(
            LearnScope.Kind, "Ones that say ${LearnText.quoteList(words)}", "From anyone on ${c.appLabel}. A message with ${if (words.size > 1) "those words" else "that word"} counts too.",
            keywords = words, sender = who,
        ).takeIf { news }
        val person = LearnChoice(
            LearnScope.Sender, if (c.isGroup) "Everything in \u201C$who\u201D" else "Everything from $who",
            if (c.isGroup) "This group only. Your other ${c.appLabel} chats aren't touched." else "On ${c.appLabel} only. Everyone else stays as they are.",
            keywords = if (news) words else emptyList(), sender = who,
        ).takeIf { who.isNotEmpty() && !who.equals(c.appLabel, ignoreCase = true) }
        return listOfNotNull(kind, person, all(c, "Every notification from ${c.appLabel}, messages from people too.", who))
    }

    private fun forApp(c: LearnCard): List<LearnChoice> {
        val from = c.sender?.trim()?.takeIf { c.packageName in email && it.isNotEmpty() && !it.equals(c.appLabel, ignoreCase = true) }
        val words = if (c.quiet) emptyList() else LearnText.keywords(listOf(c.title, c.preview).joinToString("\n"), listOf(from, c.appLabel), max = 3)
        return listOfNotNull(
            from?.let { LearnChoice(LearnScope.Sender, "Everything from $it", "In ${c.appLabel} only. Other senders stay as they are.", keywords = words, sender = it) },
            LearnChoice(
                LearnScope.Kind, "Ones that say ${LearnText.quoteList(words)}", "Other ${c.appLabel} notifications stay as they are.",
                keywords = words, sender = from,
            ).takeIf { words.isNotEmpty() },
            all(c, "Every notification from ${c.appLabel}.", from),
        )
    }

    private fun all(c: LearnCard, detail: String, sender: String?) = LearnChoice(LearnScope.App, "All of ${c.appLabel}", detail, sender = sender)

    /** For something in the Running row: only its "still running" notification, never the app's other ones. */
    fun forRunning(n: RunningNote): LearnChoice {
        val status = n.status
        val words = status?.let { LearnText.keywords(it, listOf(n.appLabel), max = 4) }.orEmpty()
        return if (words.isEmpty()) LearnChoice(LearnScope.Ongoing, "${n.appLabel} while it's running", "", notMessages = true)
        else LearnChoice(LearnScope.Kind, "Just \u201C$status\u201D", "", keywords = words, notMessages = true)
    }

    /** A card as the rules see it. */
    fun subject(c: LearnCard) = LearnSubject(
        packageName = c.packageName,
        names = listOfNotNull(c.sender, c.title),
        text = listOf(c.title, c.preview).joinToString("\n"),
        status = kind(c) == Kind.Status,
    )

    fun rule(c: LearnCard, action: LearnAction, choice: LearnChoice, now: Long, id: String) = LearnedRule(
        id = id,
        packageName = c.packageName,
        appLabel = c.appLabel,
        scope = choice.scope,
        sender = choice.sender,
        keywords = choice.keywords.map { it.lowercase() }.distinct(),
        action = action,
        createdAt = now,
        notMessages = choice.notMessages,
    )
}
