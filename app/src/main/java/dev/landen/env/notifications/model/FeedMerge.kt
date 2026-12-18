package dev.landen.env.notifications.model

/**
 * Merging a new draft into an existing Feed row. Messaging apps re-post the same notification
 * with more messages, so only messages newer than what we've already seen count as new.
 */
object FeedMerge {

    data class RowState(
        val unreadCount: Int,
        val totalCount: Int,
        val latestTime: Long,
        val lastMessageTime: Long,
        val preview: String,
        val title: String,
    )

    data class Result(val state: RowState, val newMessages: List<CapturedMessage>, val changed: Boolean)

    fun merge(existing: RowState?, draft: FeedDraft, postTime: Long): Result {
        val msgs = draft.messages.ifEmpty { listOf(CapturedMessage(draft.sender, draft.preview.ifBlank { draft.title }, postTime)) }
        val newestTime = maxOf(postTime, msgs.maxOf { it.time })
        if (existing == null) {
            val incoming = msgs.count { !it.isSelf }.coerceAtLeast(if (msgs.all { it.isSelf }) 0 else 1)
            return Result(
                RowState(incoming, msgs.size, newestTime, msgs.maxOf { it.time }, draft.preview, draft.title),
                msgs,
                changed = true,
            )
        }
        val fresh = msgs.filter { it.time > existing.lastMessageTime }
        // Same text re-posted (an app refreshing its notification) isn't new.
        val reallyNew = if (draft.messages.isEmpty()) {
            fresh.filter { draft.preview != existing.preview || draft.title != existing.title }
        } else fresh
        val incoming = reallyNew.count { !it.isSelf }
        // You replied from somewhere: the conversation is read.
        val repliedSince = reallyNew.lastOrNull()?.isSelf == true
        val unread = if (repliedSince) 0 else existing.unreadCount + incoming
        val changed = reallyNew.isNotEmpty() || draft.preview != existing.preview || draft.title != existing.title
        return Result(
            RowState(
                unreadCount = unread,
                totalCount = existing.totalCount + reallyNew.size,
                latestTime = if (reallyNew.isNotEmpty()) maxOf(existing.latestTime, newestTime) else existing.latestTime,
                lastMessageTime = maxOf(existing.lastMessageTime, msgs.maxOf { it.time }),
                preview = draft.preview.ifBlank { existing.preview },
                title = draft.title,
            ),
            reallyNew,
            changed,
        )
    }
}
