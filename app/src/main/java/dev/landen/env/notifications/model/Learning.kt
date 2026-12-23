package dev.landen.env.notifications.model

/**
 * Long-press learning: hold a Feed card and teach the Feed what to do with ones like it.
 * Plain Kotlin (no Android), so matching and wording are unit tested.
 *
 * Rules never store the notification's text, only a few keywords, the sender's name (for "from this
 * person") and the app. That's also what goes in a backup.
 */
enum class LearnAction {
    /** Skip the Feed entirely (still saved in the Raw log, still on the phone's own shade). */
    Hide,

    /** Fold into Noise. */
    Quiet,

    /** Move to People, the top section. */
    Important,

    /** Out of the cards and into the Running row, for as long as it's up. */
    Persistent;

    companion object {
        fun parse(s: String?): LearnAction? = entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
    }
}

enum class LearnScope {
    /** This app + notifications that mention the same words. */
    Kind,

    /** This app + this sender. */
    Sender,

    /** Everything from this app. */
    App,

    /** This app talking about itself ("Updating messages…"), never a message ([StatusNote]). */
    Status,

    /** This app's "still running" notification ([Running]), never its other ones. */
    Ongoing;

    /** Lower wins: the narrower a rule is, the more it counts. */
    internal val rank: Int get() = when (this) {
        Kind -> 0
        Status -> 1
        Ongoing -> 2
        Sender -> 3
        App -> 4
    }

    companion object {
        fun parse(s: String?): LearnScope? = entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
    }
}

/** What a rule looks at: one notification, or a card already in the Feed. */
data class LearnSubject(
    val packageName: String,
    /** The sender and the title: for chats, usually the person. */
    val names: List<String>,
    /** The newest text only (never the whole chat history, so one old ping can't hide a real chat). */
    val text: String,
    /** The app talking about itself, not a person ([StatusNote]). */
    val status: Boolean = false,
    /** Something that's still running ([Running]). */
    val ongoing: Boolean = false,
) {
    companion object {
        fun of(c: Captured, status: Boolean, ongoing: Boolean, draft: FeedDraft? = null) = LearnSubject(
            packageName = c.packageName,
            names = listOfNotNull(draft?.sender, draft?.title, c.title),
            text = listOfNotNull(draft?.title, draft?.preview, c.title, c.text, c.bigText, c.messages.lastOrNull()?.text).joinToString("\n"),
            status = status,
            ongoing = ongoing,
        )
    }
}

data class LearnedRule(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val scope: LearnScope,
    /** Used when [scope] is [LearnScope.Sender]. Kept either way so you can change the scope later. */
    val sender: String? = null,
    /** Used when [scope] is [LearnScope.Kind]: every one of these has to appear (similar word forms count). */
    val keywords: List<String> = emptyList(),
    val action: LearnAction,
    val createdAt: Long,
    /** Made from a status or running notification, so it can never match a message ([LearnScope.Kind] only). */
    val notMessages: Boolean = false,
) {
    /** Same app, same scope, same who/what: a newer pick replaces the older one. */
    fun sameTarget(o: LearnedRule): Boolean {
        if (packageName != o.packageName || scope != o.scope) return false
        return when (scope) {
            LearnScope.App, LearnScope.Status, LearnScope.Ongoing -> true
            LearnScope.Sender -> sender.orEmpty().equals(o.sender.orEmpty(), ignoreCase = true)
            LearnScope.Kind -> notMessages == o.notMessages && keywords.map { it.lowercase() }.toSet() == o.keywords.map { it.lowercase() }.toSet()
        }
    }

    /** Scopes this rule can switch to in Settings (it keeps the sender and keywords it was made with). */
    val possibleScopes: List<LearnScope>
        get() = when {
            scope == LearnScope.Ongoing -> listOf(LearnScope.Ongoing)
            notMessages || scope == LearnScope.Status -> buildList {
                if (keywords.isNotEmpty()) add(LearnScope.Kind)
                add(LearnScope.Status)
            }
            else -> buildList {
                if (keywords.isNotEmpty()) add(LearnScope.Kind)
                if (!sender.isNullOrBlank()) add(LearnScope.Sender)
                add(LearnScope.App)
            }
        }

    fun matches(s: LearnSubject): Boolean {
        if (s.packageName != packageName) return false
        return when (scope) {
            LearnScope.App -> true
            LearnScope.Status -> s.status
            LearnScope.Ongoing -> s.ongoing
            LearnScope.Sender -> {
                val who = sender?.trim()?.lowercase() ?: return false
                s.names.any { it.trim().lowercase() == who }
            }
            LearnScope.Kind -> {
                if (keywords.isEmpty() || (notMessages && !s.status && !s.ongoing)) return false
                val have = LearnText.words(s.text).map(LearnText::stem).toSet()
                keywords.all { LearnText.stem(it.lowercase()) in have }
            }
        }
    }

    /** True when this would also catch people writing to you, because its words are in every message. */
    val catchesMessages: Boolean
        get() = action == LearnAction.Hide && scope == LearnScope.Kind && !notMessages && keywords.all { it in LearnText.MESSAGE_WORDS }

    /** Rules from before there were status notes stay exactly as they were written ("v1"). */
    fun encode(): String = (
        listOf(if (notMessages) "v2" else "v1", id, packageName, appLabel, scope.name, sender.orEmpty(), keywords.joinToString(" "), action.name, createdAt.toString()) +
            if (notMessages) listOf("notMessages") else emptyList()
    ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }

    companion object {
        fun decode(line: String): LearnedRule? {
            val p = line.split('\t')
            if (!(p.size == 9 && p[0] == "v1") && !(p.size == 10 && p[0] == "v2")) return null
            val scope = LearnScope.parse(p[4]) ?: return null
            val action = LearnAction.parse(p[7]) ?: return null
            if (p[1].isBlank() || p[2].isBlank()) return null
            val keywords = p[6].split(' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val sender = p[5].ifBlank { null }
            if (scope == LearnScope.Kind && keywords.isEmpty()) return null
            if (scope == LearnScope.Sender && sender == null) return null
            return LearnedRule(p[1], p[2], p[3].ifBlank { p[2].substringAfterLast('.') }, scope, sender, keywords, action, p[8].toLongOrNull() ?: 0L, notMessages = p.getOrNull(9) == "notMessages")
        }

        fun decodeAll(text: String): List<LearnedRule> = text.lines().mapNotNull { decode(it) }
        fun encodeAll(rules: List<LearnedRule>): String = rules.joinToString("\n") { it.encode() }
    }
}

object LearnedRules {
    /** Most specific first (kind of text, status, running, then a person, then a whole app), then newest. */
    private val order = compareBy<LearnedRule>({ it.scope.rank }, { -it.createdAt })

    fun firstMatch(rules: List<LearnedRule>, subject: LearnSubject): LearnedRule? =
        rules.sortedWith(order).firstOrNull { it.matches(subject) }

    /** What a rule applies to, in plain words: "Snapchat notifications that mention "updated" and "location"". */
    fun describeTarget(r: LearnedRule): String = describeTarget(r.appLabel, r.scope, r.sender, r.keywords, r.notMessages)

    fun describeTarget(app: String, scope: LearnScope, sender: String?, keywords: List<String>, notMessages: Boolean = false): String = when (scope) {
        LearnScope.App -> "All $app notifications"
        LearnScope.Sender -> "$app notifications from ${sender ?: "this sender"}"
        LearnScope.Kind -> "$app ${if (notMessages) "status notes" else "notifications"} that mention ${LearnText.quoteList(keywords)}"
        LearnScope.Status -> "All $app status notes"
        LearnScope.Ongoing -> "$app notifications that stay up while it's running"
    }

    fun describeAction(a: LearnAction): String = when (a) {
        LearnAction.Hide -> "won't show in the Feed"
        LearnAction.Quiet -> "go to Noise"
        LearnAction.Important -> "go to People, at the top"
        LearnAction.Persistent -> "go to the Running row"
    }

    fun describe(r: LearnedRule): String = "${describeTarget(r)} ${describeAction(r.action)}."

    fun sectionFor(a: LearnAction): Section? = when (a) {
        LearnAction.Hide, LearnAction.Persistent -> null
        LearnAction.Quiet -> Section.Noise
        LearnAction.Important -> Section.People
    }
}

/** Turning a card's text into the few words that make it "this kind" of notification. */
object LearnText {
    private val WORD = Regex("[\\p{L}][\\p{L}']*")

    /** Words every message notification has. On their own they'd catch all of them. */
    val MESSAGE_WORDS = setOf(
        "chat", "chats", "snap", "snaps", "message", "messages", "sent", "text", "texted", "photo", "video", "reply", "replied", "someone",
    )

    private val STOP = setOf(
        "the", "and", "for", "you", "your", "yours", "are", "was", "were", "has", "have", "had", "his", "her", "hers",
        "their", "theirs", "they", "them", "this", "that", "these", "those", "with", "from", "just", "now", "new", "into",
        "about", "our", "out", "not", "but", "all", "can", "will", "would", "its", "it's", "get", "got", "see", "one",
        "here", "there", "what", "who", "how", "when", "been", "being", "also", "than", "then", "too", "very", "via",
        "more", "some", "any", "off", "per", "she", "him", "hey", "yes", "let", "lets", "let's",
        // Times change from one ping to the next, so they'd stop "ones like this" from matching.
        "min", "mins", "minute", "minutes", "sec", "secs", "second", "seconds", "hour", "hours", "ago", "today",
        "yesterday", "tomorrow", "tonight", "morning", "afternoon", "evening", "day", "days", "week", "weeks",
    )

    /** Lowercase words, letters only (numbers, emoji and the [code] placeholder are dropped). */
    fun words(s: String): List<String> =
        WORD.findAll(s.replace(CodeDetector.PLACEHOLDER, " ").lowercase()).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()

    /** Crude word stem so "updates", "updated" and "updating" count as the same word. */
    fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ied") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 4 && w.endsWith("es") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }.let { if (it.length > 3 && it.endsWith("e")) it.dropLast(1) else it }

    /**
     * Keywords for "ones like this": the card's words minus names (the sender, the chat, the app),
     * numbers, short and filler words. Capitalized words in mid-sentence are treated as names too,
     * unless that would leave nothing. At most [max] words, in the order they appear.
     */
    fun keywords(text: String, names: List<String?>, max: Int = 5): List<String> {
        val nameWords = names.filterNotNull().flatMap { words(it) }.toSet()
        val clean = text.replace(CodeDetector.PLACEHOLDER, " ")
        val probableNames = HashSet<String>()
        for (m in WORD.findAll(clean)) {
            val w = m.value
            if (w.length < 2 || !w.first().isUpperCase() || w.all { it.isUpperCase() }) continue
            val before = clean.substring(0, m.range.first).trimEnd()
            if (before.isNotEmpty() && before.last() !in ".!?:\n") probableNames += w.lowercase().trim('\'')
        }
        val base = words(clean).filter { it.length >= 3 && it !in STOP && it !in nameWords }.distinct()
        val withoutNames = base.filter { it !in probableNames }
        return (withoutNames.ifEmpty { base }).take(max)
    }

    fun quoteList(words: List<String>): String {
        val q = words.map { "\u201C$it\u201D" }
        return when (q.size) {
            0 -> "these words"
            1 -> q[0]
            2 -> "${q[0]} and ${q[1]}"
            else -> q.dropLast(1).joinToString(", ") + " and " + q.last()
        }
    }
}
