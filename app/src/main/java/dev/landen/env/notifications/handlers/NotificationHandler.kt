package dev.landen.env.notifications.handlers

import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.Categories
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.GroupMode
import dev.landen.env.notifications.model.Grouping
import dev.landen.env.notifications.model.Section

/**
 * Turns one notification into a Feed draft. Specific apps get their own handler; anything
 * they can't handle falls back to [DefaultHandler] (see [Handlers.handle]).
 * Handlers must cope with null/unknown fields and with com.android.shell test posts.
 */
interface NotificationHandler {
    val name: String
    fun handle(c: Captured): FeedDraft
}

/** The plain parse every handler starts from. */
internal data class Parsed(
    val sender: String?,
    val title: String,
    val preview: String,
    val messages: List<CapturedMessage>,
    val isConversation: Boolean,
    val isGroup: Boolean,
)

internal fun parseBasic(c: Captured): Parsed {
    val msgs = c.messages.filter { it.text.isNotBlank() }
    if (msgs.isNotEmpty()) {
        val last = msgs.last()
        val lastSender = if (last.isSelf) "You" else last.sender
        val sender = msgs.lastOrNull { !it.isSelf }?.sender ?: c.title
        val title = c.conversationTitle?.takeIf { it.isNotBlank() }
            ?: sender?.takeIf { it.isNotBlank() }
            ?: c.title?.takeIf { it.isNotBlank() }
            ?: c.label
        val preview = if (c.isGroupConversation && lastSender != null) "$lastSender: ${last.text}" else last.text
        return Parsed(sender, title, preview, msgs, isConversation = true, isGroup = c.isGroupConversation)
    }
    val title = c.title?.takeIf { it.isNotBlank() } ?: c.label
    val preview = (c.bigText ?: c.text ?: c.textLines.lastOrNull()).orEmpty().trim()
    val single = CapturedMessage(sender = c.title, text = preview.ifBlank { title }, time = c.postTime)
    return Parsed(
        sender = c.title,
        title = title,
        preview = preview,
        messages = listOf(single),
        isConversation = c.category == Categories.MESSAGE,
        isGroup = c.isGroupConversation,
    )
}

internal fun draftOf(
    c: Captured,
    p: Parsed,
    section: Section,
    mode: GroupMode,
    handler: String,
    batchName: String = "batch",
    passThrough: Boolean = false,
    threadTitle: String = p.title,
): FeedDraft = FeedDraft(
    threadKey = Grouping.threadKey(c, mode, threadTitle, batchName),
    section = section,
    sender = p.sender,
    conversationId = c.shortcutId,
    title = p.title,
    preview = p.preview,
    isConversation = p.isConversation,
    isGroup = p.isGroup,
    messages = p.messages,
    handler = handler,
    passThrough = passThrough,
)

object DefaultHandler : NotificationHandler {
    override val name = "default"

    private val passThroughCategories = setOf(Categories.CALL, Categories.ALARM)

    override fun handle(c: Captured): FeedDraft {
        val p = parseBasic(c)
        val section = when {
            c.category == Categories.CALL || c.category == Categories.MISSED_CALL -> Section.People
            p.isConversation -> Section.People
            else -> Section.Updates
        }
        val mode = if (p.isConversation) GroupMode.Conversation else GroupMode.ByKey
        return draftOf(c, p, section, mode, name, passThrough = c.category in passThroughCategories)
    }
}
