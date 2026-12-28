package dev.landen.env.notifications.handlers

import dev.landen.env.gmail.MailCards
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.GroupMode
import dev.landen.env.notifications.model.Section

/** Samsung Messages / Google Messages: People, one row per conversation. */
object MessagesHandler : NotificationHandler {
    override val name = "messages"
    val packages = setOf("com.samsung.android.messaging", "com.google.android.apps.messaging")

    override fun handle(c: Captured): FeedDraft {
        val p = parseBasic(c).copy(isConversation = true)
        return draftOf(c, p, Section.People, GroupMode.Conversation, name)
    }
}

/** GroupMe: group chats go to Clubs & work, DMs to People. One row per chat. */
object GroupMeHandler : NotificationHandler {
    override val name = "groupme"
    const val PACKAGE = "com.groupme.android"
    private val namePrefix = Regex("^([^:\\n]{1,40}):\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)

    override fun handle(c: Captured): FeedDraft {
        var p = parseBasic(c).copy(isConversation = true)
        var isGroup = c.isGroupConversation
        if (c.messages.isEmpty()) {
            // Plain notifications look like title = chat name, text = "Name: message".
            val m = namePrefix.find(p.preview)
            if (m != null) {
                val who = m.groupValues[1].trim()
                p = p.copy(sender = who, messages = p.messages.map { it.copy(sender = who, text = m.groupValues[2]) })
                if (!who.equals(c.title, ignoreCase = true)) isGroup = true
            }
        } else if (c.conversationTitle != null && c.messages.any { !it.isSelf && it.sender != c.conversationTitle }) {
            isGroup = true
        }
        p = p.copy(isGroup = isGroup)
        val section = if (isGroup) Section.Clubs else Section.People
        // Group by chat name: GroupMe's own title, not the last sender.
        val chat = c.conversationTitle ?: c.title ?: p.title
        return draftOf(c, p.copy(title = chat), section, GroupMode.Conversation, name, threadTitle = chat)
    }
}

/** Snapchat: People. Often content-free, so show "New chat from X". Typing pings are Noise. */
object SnapchatHandler : NotificationHandler {
    override val name = "snapchat"
    const val PACKAGE = "com.snapchat.android"
    private val generic = Regex("(?i)^(sent you a (chat|snap|message)|new (chat|snap)|is typing.*|sent a (chat|snap))\\.?$")
    private val typing = Regex("(?i)typing")

    override fun handle(c: Captured): FeedDraft {
        var p = parseBasic(c).copy(isConversation = true)
        val who = p.sender ?: c.title ?: "someone"
        if (typing.containsMatchIn(p.preview) && c.messages.isEmpty()) {
            return draftOf(c, p.copy(preview = "$who is typing"), Section.Noise, GroupMode.Batch, name, batchName = "typing")
        }
        if (p.preview.isBlank() || generic.matches(p.preview.trim())) {
            val nice = if (p.preview.contains("snap", ignoreCase = true)) "New snap from $who" else "New chat from $who"
            p = p.copy(preview = nice, messages = p.messages.map { it.copy(text = nice) })
        }
        return draftOf(c, p, Section.People, GroupMode.Conversation, name)
    }
}

/** Instagram: DMs to People; likes, follows and the rest batch into one Noise row. */
object InstagramHandler : NotificationHandler {
    override val name = "instagram"
    const val PACKAGE = "com.instagram.android"
    private val dmText = Regex("(?i)(sent you a message|sent a message|messaged you|replied to your story|reacted to your message|sent you a (reel|post|photo|video)|wants to send you a message)")
    private val mention = Regex("(?i)(mentioned you|tagged you|commented|replied to your comment)")

    override fun handle(c: Captured): FeedDraft {
        val p = parseBasic(c)
        val isDm = c.messages.isNotEmpty() || c.category == "msg" || !c.shortcutId.isNullOrBlank() ||
            dmText.containsMatchIn(p.preview) || dmText.containsMatchIn(c.title.orEmpty())
        return when {
            isDm -> draftOf(c, p.copy(isConversation = true), Section.People, GroupMode.Conversation, name)
            mention.containsMatchIn(p.preview) -> draftOf(c, p, Section.Updates, GroupMode.ByKey, name)
            else -> draftOf(c, p.copy(title = "Instagram activity"), Section.Noise, GroupMode.Batch, name, batchName = "activity")
        }
    }
}

/** Email apps: one row per email with sender, subject, preview. */
internal fun parseEmail(c: Captured): Parsed {
    val base = parseBasic(c)
    val sender = c.title?.takeIf { it.isNotBlank() } ?: c.label
    val big = c.bigText?.trim().orEmpty()
    val text = c.text?.trim().orEmpty()
    // Usually text = subject and bigText = "subject\npreview". Sometimes text = preview only.
    val subject: String
    val preview: String
    if (big.isNotEmpty()) {
        val firstLine = big.lineSequence().first().trim()
        subject = if (text.isNotEmpty() && big.startsWith(text)) text else firstLine
        preview = big.removePrefix(subject).trim()
    } else if (c.textLines.isNotEmpty()) {
        subject = text.ifEmpty { c.textLines.first() }
        preview = c.textLines.joinToString(" · ")
    } else {
        subject = text
        preview = ""
    }
    val title = subject.ifBlank { "(no subject)" }
    return base.copy(
        sender = sender,
        title = title,
        preview = preview,
        messages = listOf(base.messages.first().copy(sender = sender, text = if (preview.isBlank()) title else "$title\n$preview".trim())),
        isConversation = false,
    )
}

object OutlookHandler : NotificationHandler {
    override val name = "outlook"
    const val PACKAGE = "com.microsoft.office.outlook"

    override fun handle(c: Captured): FeedDraft =
        draftOf(c, parseEmail(c), Section.School, GroupMode.PerItem, name)
}

object GmailHandler : NotificationHandler {
    override val name = "gmail"
    const val PACKAGE = "com.google.android.gm"

    override fun handle(c: Captured): FeedDraft {
        val draft = draftOf(c, parseEmail(c), Section.Updates, GroupMode.PerItem, name)
        // Read from the inbox itself: a reply in the same conversation goes on the same card.
        return if (MailCards.isMail(c)) draft.copy(threadKey = MailCards.threadKey(c.groupKey ?: c.key)) else draft
    }
}

/** Canvas: School. Due dates go to To-do in M6. */
object CanvasHandler : NotificationHandler {
    override val name = "canvas"
    const val PACKAGE = "com.instructure.candroid"

    override fun handle(c: Captured): FeedDraft =
        draftOf(c, parseBasic(c), Section.School, GroupMode.ByKey, name)
}

/** Lock Party: shown as-is, never hidden or dismissed. */
object LockPartyHandler : NotificationHandler {
    override val name = "lockparty"

    override fun handle(c: Captured): FeedDraft =
        draftOf(c, parseBasic(c).copy(isConversation = false), Section.Updates, GroupMode.ByKey, name, passThrough = true)
}
