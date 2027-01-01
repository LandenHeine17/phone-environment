package dev.landen.env.notifications.model

/**
 * One notification, copied out of Android's StatusBarNotification into plain Kotlin.
 * No Android types, so everything downstream (redaction, handlers, grouping) is unit tested.
 * Samples for the injector and the tests use this same shape as JSON (see [CapturedJson]).
 */
data class Captured(
    val packageName: String,
    val appLabel: String? = null,
    val key: String,
    val postTime: Long,
    val groupKey: String? = null,
    val flags: Int = 0,
    val category: String? = null,
    val channelId: String? = null,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val subText: String? = null,
    val textLines: List<String> = emptyList(),
    val conversationTitle: String? = null,
    val isGroupConversation: Boolean = false,
    val selfName: String? = null,
    val people: List<String> = emptyList(),
    val shortcutId: String? = null,
    val messages: List<CapturedMessage> = emptyList(),
    val actions: List<CapturedAction> = emptyList(),
    val isGroupSummary: Boolean = false,
    val isOngoing: Boolean = false,
    val hasFullScreenIntent: Boolean = false,
    val hasContentIntent: Boolean = false,
    /** A progress bar that's actually counting (not the endless kind). */
    val hasProgress: Boolean = false,
    /** A music or video player's notification. */
    val isMedia: Boolean = false,
    /** Posted by a part of the phone that isn't an app you can open. */
    val isPhonePart: Boolean = false,
) {
    val fromPhone: Boolean get() = isPhonePart || PhoneItself.isIt(packageName)

    val label: String get() = appLabel?.takeIf { it.isNotBlank() } ?: packageName.substringAfterLast('.')

    /** Every bit of text, for code detection and keyword rules. */
    fun allText(): List<String> = buildList {
        title?.let(::add)
        text?.let(::add)
        bigText?.let(::add)
        subText?.let(::add)
        conversationTitle?.let(::add)
        addAll(textLines)
        messages.forEach { add(it.text) }
    }

    /** Same notification with every text field passed through [f]. */
    fun mapText(f: (String) -> String): Captured = copy(
        title = title?.let(f),
        text = text?.let(f),
        bigText = bigText?.let(f),
        subText = subText?.let(f),
        conversationTitle = conversationTitle?.let(f),
        textLines = textLines.map(f),
        messages = messages.map { it.copy(text = f(it.text)) },
    )
}

data class CapturedMessage(
    val sender: String?,
    val text: String,
    val time: Long,
    val isSelf: Boolean = false,
)

data class CapturedAction(
    val index: Int,
    val title: String,
    val hasRemoteInput: Boolean,
    /** Notification.Action.SEMANTIC_ACTION_* (0 = none, 1 = reply, 2 = mark as read, ...). */
    val semantic: Int = 0,
)

/** Android notification categories we care about (copied so tests don't need Android). */
object Categories {
    const val CALL = "call"
    const val MISSED_CALL = "missed_call"
    const val ALARM = "alarm"
    const val REMINDER = "reminder"
    const val EVENT = "event"
    const val NAVIGATION = "navigation"
    const val TRANSPORT = "transport"
    const val MESSAGE = "msg"
    const val EMAIL = "email"
    const val SOCIAL = "social"
    const val STOPWATCH = "stopwatch"
    const val PROGRESS = "progress"
    const val SYSTEM = "sys"
}
