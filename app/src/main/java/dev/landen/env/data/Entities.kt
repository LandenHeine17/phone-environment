package dev.landen.env.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Data model (see DATA_MODEL.md for the full sketch):
 *
 *   RawNotification  every capture, redacted, kept 7 days (debug/Raw log)
 *        |
 *   FeedItem         one row in the Feed = one conversation / email / app update, kept 30 days
 *        |
 *   FeedMessage      the messages inside a row (chat history, the email body)
 *
 *   Todo             M6. Links back to a FeedItem.
 *   Mode, Rule       M7. Not created yet; destructive migrations until M8 make adding them free.
 */
@Entity(
    tableName = "raw_notifications",
    indices = [Index("key"), Index("receivedAt")],
)
data class RawNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val packageName: String,
    val appLabel: String?,
    val postTime: Long,
    val receivedAt: Long,
    /** Redacted title, for the list. */
    val title: String?,
    /** Every field (redacted), as CapturedJson. */
    val json: String,
    val hadCode: Boolean,
    val codeRedactedBySystem: Boolean,
    val handler: String?,
    val handlerError: String?,
    /** "listener", "active" (loaded on connect) or "sample" (injector). */
    val source: String,
    val skippedFromFeed: Boolean,
)

@Entity(
    tableName = "feed_items",
    indices = [Index(value = ["threadKey"], unique = true), Index("latestTime"), Index("lastKey")],
)
data class FeedItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadKey: String,
    val packageName: String,
    val appLabel: String,
    val section: String,
    val sender: String?,
    val conversationId: String?,
    val title: String,
    val preview: String,
    val isConversation: Boolean,
    val isGroup: Boolean,
    val unreadCount: Int,
    val totalCount: Int,
    val latestTime: Long,
    val lastMessageTime: Long,
    /** Key of the newest Android notification behind this row (for open/reply/actions). */
    val lastKey: String?,
    val isDismissed: Boolean = false,
    val dismissedAt: Long? = null,
    val originalCleared: Boolean = false,
    val passThrough: Boolean = false,
    val isSample: Boolean = false,
    val firstSeen: Long,
)

@Entity(
    tableName = "feed_messages",
    foreignKeys = [ForeignKey(entity = FeedItemEntity::class, parentColumns = ["id"], childColumns = ["feedItemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["feedItemId", "time", "sender", "textHash"], unique = true)],
)
data class FeedMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedItemId: Long,
    val sender: String,
    val text: String,
    val time: Long,
    val isSelf: Boolean,
    val textHash: String,
)

/** Sketch for M6 (To-do). Not used yet. */
@Entity(tableName = "todos", indices = [Index("status")])
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long?,
    val datePhrase: String?,
    val sourceFeedItemId: Long?,
    /** suggested / active / done / dismissed */
    val status: String,
    val createdAt: Long,
)
