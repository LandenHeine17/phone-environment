package dev.landen.env.data

import androidx.room.ColumnInfo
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
 *   Todo             M6. Links back to a FeedItem (no foreign key: the Feed cleans up after 30 days).
 *   TodoPattern      M6. Keep/dismiss counts per app + task word.
 *   Mode, Rule       M7. Rules cascade-delete with their mode.
 *   CalendarIdea     M12. A plan or a to-do found in a message: the fields pulled out and a pointer to the
 *                    Feed row, never the message itself. Purged on the Feed's 30-day schedule.
 *
 * Schema changes need a Migration in EnvDatabase. Never bump the version without one.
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
    /**
     * v3: the card left the Feed because its notification was handled somewhere else (cleared or
     * tapped in Samsung's panel, read in the app, opened from the Feed). If that app posts it
     * again, the card comes back. Cards you swiped away yourself stay away.
     */
    @ColumnInfo(defaultValue = "0") val clearedElsewhere: Boolean = false,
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

/**
 * M6. One to-do on your list. Suggestions wait in calendar_ideas until you say yes (before v6 they were
 * rows here with status "suggested"). dedupeKey stops the same one being added twice.
 */
@Entity(
    tableName = "todos",
    indices = [Index("status"), Index("dueAt"), Index(value = ["dedupeKey"], unique = true)],
)
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long?,
    val hasTime: Boolean,
    /** The words the date came from ("Friday 11:59pm"), shown next to the date. */
    val datePhrase: String?,
    val sourceFeedItemId: Long?,
    val sourcePackage: String?,
    /** "pkg|word" for learning which suggestions you keep or dismiss. */
    val patternKey: String?,
    /** manual / suggested / canvas */
    val origin: String,
    /** active / done / dismissed */
    val status: String,
    val createdAt: Long,
    val doneAt: Long?,
    val dedupeKey: String,
    /** v5: the Google Tasks id once synced to your "Phone Env" list. */
    val remoteId: String? = null,
    /** When Google Tasks last changed it (its `updated`), so a newer edit on your laptop wins. */
    val remoteUpdated: Long? = null,
    /** Changed on the phone since the last sync (pushed next time there's a connection). */
    @ColumnInfo(defaultValue = "0") val dirty: Boolean = false,
    /** Deleted on the phone, waiting to be deleted in Google Tasks too. Hidden everywhere. */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

/** M6. How often you kept or dismissed suggestions of one kind (app + task word). */
@Entity(tableName = "todo_patterns")
data class TodoPatternEntity(
    @PrimaryKey val patternKey: String,
    val accepted: Int,
    val dismissed: Int,
)

/** M7. A mode (Class, Build...). Lists are stored as newline/comma text. */
@Entity(tableName = "modes")
data class ModeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val accent: Long,
    val priority: Int,
    /** Newline-separated app keys; null = use your main pins. */
    val pinnedApps: String?,
    /** Newline-separated app keys hidden from Home (still in Search). */
    val hiddenApps: String,
    /** Comma-separated Feed sections that break through; the rest wait under "Held for later". */
    val breakthrough: String,
    /** Comma-separated Home cards, in order. */
    val cards: String,
    val isDefault: Boolean,
    val sortOrder: Int,
)

/** M7. A rule that turns a mode on: time, calendar, Wi-Fi, place or Bluetooth device. */
@Entity(
    tableName = "mode_rules",
    foreignKeys = [ForeignKey(entity = ModeEntity::class, parentColumns = ["id"], childColumns = ["modeId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("modeId")],
)
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val modeId: Long,
    /** Time / Calendar / Wifi / Location / Bluetooth */
    val type: String,
    val enabled: Boolean,
    /** Comma-separated ISO days (1 = Monday); empty = every day. */
    val days: String,
    val startMinute: Int,
    val endMinute: Int,
    val text: String,
    val calendarId: Long?,
    val lat: Double?,
    val lon: Double?,
    val radiusMeters: Int,
)

/**
 * M12. One card in Review: a plan or a to-do found in a message, waiting for your answer or already handled.
 * Holds only the pulled-out fields and a pointer to the Feed row (never the message text), and goes
 * on the Feed's 30-day schedule. The database is excluded from backups.
 */
@Entity(
    tableName = "calendar_ideas",
    indices = [Index("status"), Index("startAt"), Index(value = ["dedupeKey"], unique = true)],
)
data class CalendarIdeaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    /** event / task */
    val kind: String,
    val title: String,
    /** The calendar it would go to (one of the five allowed). */
    val calendar: String,
    val startAt: Long?,
    val endAt: Long?,
    val hasTime: Boolean,
    /** The words the date came from ("Sat 10am"). */
    val datePhrase: String?,
    val location: String?,
    val bring: String?,
    /** yes / invited / unknown */
    val going: String,
    val repeats: Boolean,
    val score: Double,
    /** See IdeaStatus. */
    val status: String,
    /** Why it's waiting for you, in a few words. */
    val reason: String?,
    val sourceKey: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val chatName: String?,
    val sender: String?,
    val feedItemId: Long?,
    val dedupeKey: String,
    /** The calendar event this added (or matched), so later changes and Undo find it. */
    val eventId: Long?,
    val byModel: Boolean,
    val fromShare: Boolean,
    val suspicious: Boolean,
    val autoAdded: Boolean,
    val decidedAt: Long?,
    /** v6: what kind of message it was ([dev.landen.env.ideas.Sort]). Null = read before December 31. */
    val sort: String? = null,
    /** v6: one word for what it's about ("practice"), for what your No quiets. */
    val topic: String? = null,
    /** v6: when the message was sent, to find it back in the chat. */
    val messageAt: Long? = null,
    /** v6: where your answers count: the chat, or the sender for email. */
    val place: String? = null,
)

/** One app seen in the Feed. */
data class AppRef(val packageName: String, val appLabel: String)

/** How many suggestions of one kind went one way. Nothing of what they said. */
data class IdeaCount(val sort: String?, val kind: String, val status: String, val why: String, val n: Int)
