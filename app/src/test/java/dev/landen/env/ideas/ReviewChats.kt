package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import java.time.LocalDateTime
import java.time.ZoneId

/** Reads the made-up chats (review_chats.txt says how they're written). */
object ReviewChats {
    data class Line(val at: Long, val who: String, val text: String)
    /** [whenText] is a day, or a day and time. */
    data class Want(val kind: String, val words: List<String>, val whenText: String?) {
        fun fits(card: String) = words.any { card.contains(it, ignoreCase = true) || card.contains(it.removeSuffix("s"), ignoreCase = true) }
    }
    data class Bait(val isTask: Boolean, val title: String, val line: Int)
    data class Chat(val set: String, val section: Section, val app: String, val title: String, val shape: String, val lines: List<Line>, val wants: List<Want>, val baits: List<Bait>) {
        val isGroup get() = shape == "group"
        val isEmail get() = shape == "email"

        fun input(i: Int, feedItemId: Long? = null): IdeaInput = lines[i].let { l ->
            IdeaInput(
                packageName = packages.getValue(app), appLabel = app, section = section, sender = l.who, title = title, text = l.text, postTime = l.at,
                isConversation = !isEmail, isGroup = isGroup, isSelf = l.who == "Me", threadKey = "$app|$title", feedItemId = feedItemId,
                before = lines.take(i).map { ChatLine(it.who, it.text, it.at, it.who == "Me") },
            )
        }
    }

    val zone: ZoneId = ZoneId.of("America/Chicago")
    private val start = LocalDateTime.of(2026, 12, 16, 10, 0).atZone(zone).toInstant().toEpochMilli()
    private val packages = mapOf(
        "Messages" to "com.samsung.android.messaging", "GroupMe" to "com.groupme.android", "Snapchat" to "com.snapchat.android", "Slack" to "com.Slack",
        "Outlook" to "com.microsoft.office.outlook", "Gmail" to "com.google.android.gm", "Instagram" to "com.instagram.android",
    )

    val all: List<Chat> by lazy {
        val text = ReviewChats::class.java.getResource("/review_chats.txt")!!.readText()
        text.split(Regex("(?m)^=== ")).drop(1).map { block ->
            val rows = block.trim().lines().filter { it.isNotBlank() && !it.startsWith("#") }
            val head = rows[0].split("|").map { it.trim() }
            Chat(
                head[0], Section.valueOf(head[1]), head[2], head[3], head[4],
                lines = rows.mapNotNull { Regex("\\+(\\d+) ([^:]+): (.*)").matchEntire(it)?.groupValues }.map { (_, min, who, said) -> Line(start + min.toLong() * 60_000, who, said) },
                wants = rows.mapNotNull { Regex("want (\\w+) \"([^\"]*)\" ?(\\S*)").matchEntire(it.trim())?.groupValues }.map { (_, k, w, d) -> Want(k, w.split("|"), d.ifEmpty { null }) },
                baits = rows.mapNotNull { Regex("bait (\\w+) \"([^\"]*)\" (\\d+)").matchEntire(it.trim())?.groupValues }.map { (_, k, w, n) -> Bait(k == "todo", w, n.toInt()) },
            )
        }
    }
}
