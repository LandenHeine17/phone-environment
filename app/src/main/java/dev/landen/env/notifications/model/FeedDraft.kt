package dev.landen.env.notifications.model

/** What a handler makes of a notification, before it's merged into a Feed row. */
data class FeedDraft(
    val threadKey: String,
    val section: Section,
    val sender: String?,
    val conversationId: String?,
    val title: String,
    val preview: String,
    val isConversation: Boolean,
    val isGroup: Boolean,
    /** Messages to add to the row's history (for non-chats: the one item itself). */
    val messages: List<CapturedMessage>,
    val handler: String,
    /** Calls, alarms, Lock Party: never hidden, never dismissed. */
    val passThrough: Boolean = false,
)
