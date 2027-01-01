package dev.landen.env.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RawDao {
    @Insert
    suspend fun insert(raw: RawNotificationEntity): Long

    @Query("SELECT COUNT(*) FROM raw_notifications WHERE `key` = :key AND postTime = :postTime")
    suspend fun countSame(key: String, postTime: Long): Int

    @Query("SELECT COUNT(*) FROM raw_notifications WHERE `key` = :key")
    suspend fun countKey(key: String): Int

    @Query("DELETE FROM raw_notifications WHERE `key` LIKE :start || '%'")
    suspend fun deleteKeysStarting(start: String)

    @Query("SELECT * FROM raw_notifications ORDER BY receivedAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 500): Flow<List<RawNotificationEntity>>

    @Query("SELECT * FROM raw_notifications WHERE id = :id")
    suspend fun get(id: Long): RawNotificationEntity?

    @Query("SELECT COUNT(*) FROM raw_notifications")
    suspend fun count(): Int

    @Query("DELETE FROM raw_notifications WHERE receivedAt < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM raw_notifications")
    suspend fun deleteAll()

    @Query("UPDATE raw_notifications SET handlerError = :error WHERE id = :id")
    suspend fun setHandlerError(id: Long, error: String)

    @Query("DELETE FROM raw_notifications WHERE source = 'sample'")
    suspend fun deleteSamples()
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feed_items WHERE threadKey = :threadKey")
    suspend fun byThread(threadKey: String): FeedItemEntity?

    @Query("SELECT * FROM feed_items WHERE id = :id")
    suspend fun get(id: Long): FeedItemEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: FeedItemEntity): Long

    @Update
    suspend fun update(item: FeedItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessages(messages: List<FeedMessageEntity>)

    @Query("SELECT * FROM feed_items WHERE isDismissed = 0 ORDER BY latestTime DESC LIMIT 600")
    fun observeVisible(): Flow<List<FeedItemEntity>>

    @Query("SELECT * FROM feed_items WHERE isDismissed = 1 ORDER BY dismissedAt DESC LIMIT 200")
    fun observeDismissed(): Flow<List<FeedItemEntity>>

    @Query("SELECT * FROM feed_messages WHERE feedItemId = :id ORDER BY time DESC LIMIT :limit")
    suspend fun recentMessages(id: Long, limit: Int = 5): List<FeedMessageEntity>

    @Query("SELECT * FROM feed_messages WHERE feedItemId = :id ORDER BY time DESC LIMIT :limit")
    fun observeMessages(id: Long, limit: Int = 30): Flow<List<FeedMessageEntity>>

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE lastKey = :key")
    suspend fun markReadByKey(key: String)

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE isDismissed = 0")
    suspend fun markAllRead()

    @Query("UPDATE feed_items SET isDismissed = 1, dismissedAt = :now, unreadCount = 0, clearedElsewhere = 0 WHERE id = :id")
    suspend fun dismiss(id: Long, now: Long)

    /** Handled somewhere else (Samsung's panel, the app itself): hide it, but let a re-post bring it back. */
    @Query("UPDATE feed_items SET isDismissed = 1, dismissedAt = :now, unreadCount = 0, clearedElsewhere = 1 WHERE id = :id AND isDismissed = 0")
    suspend fun dismissHandled(id: Long, now: Long): Int

    @Query("UPDATE feed_items SET isDismissed = 0, dismissedAt = NULL, clearedElsewhere = 0 WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("SELECT * FROM feed_items WHERE lastKey = :key ORDER BY latestTime DESC LIMIT 1")
    suspend fun byLastKey(key: String): FeedItemEntity?

    /** Cards that should still have a notification in Samsung's panel (for the check on reconnect). */
    @Query("SELECT * FROM feed_items WHERE isDismissed = 0 AND originalCleared = 0 AND isSample = 0 AND lastKey IS NOT NULL")
    suspend fun visibleBackedByShade(): List<FeedItemEntity>

    @Query("UPDATE feed_items SET originalCleared = 1 WHERE id = :id")
    suspend fun markOriginalCleared(id: Long)

    @Query("UPDATE feed_items SET section = :section WHERE id = :id")
    suspend fun setSection(id: Long, section: String)

    @Query("UPDATE feed_items SET section = :section WHERE packageName = :pkg AND (:sender IS NULL OR LOWER(sender) = LOWER(:sender) OR LOWER(title) = LOWER(:sender))")
    suspend fun resection(pkg: String, sender: String?, section: String)

    @Query("DELETE FROM feed_items WHERE latestTime < :before")
    suspend fun deleteOlderThan(before: Long): Int

    /** Apps that showed up in the Feed (for Settings → Suggestions from messages). */
    @Query("SELECT packageName, MAX(appLabel) AS appLabel FROM feed_items WHERE isSample = 0 GROUP BY packageName ORDER BY appLabel COLLATE NOCASE")
    suspend fun apps(): List<AppRef>

    @Query("SELECT title FROM feed_items WHERE threadKey = :threadKey LIMIT 1")
    suspend fun titleForThread(threadKey: String): String?

    /** One app's cards from around then (for the same email coming in two ways). */
    @Query("SELECT * FROM feed_items WHERE packageName = :pkg AND latestTime BETWEEN :from AND :to ORDER BY latestTime DESC")
    suspend fun around(pkg: String, from: Long, to: Long): List<FeedItemEntity>

    /** Cards of emails read from the inbox that are still up. */
    @Query("SELECT * FROM feed_items WHERE isDismissed = 0 AND latestTime >= :since AND threadKey LIKE :start || '%'")
    suspend fun visibleStarting(start: String, since: Long): List<FeedItemEntity>

    @Query("DELETE FROM feed_items WHERE threadKey LIKE :start || '%'")
    suspend fun deleteThreadsStarting(start: String)

    @Query("SELECT COUNT(*) FROM feed_items WHERE isDismissed = 0 AND isSample = 0")
    suspend fun countVisible(): Int

    @Query("DELETE FROM feed_items WHERE isSample = 1")
    suspend fun deleteSamples()

    @Query("DELETE FROM feed_items")
    suspend fun deleteAll()
}

@Dao
interface TodoDao {
    @Query("SELECT * FROM todos WHERE status != 'dismissed' AND deleted = 0 ORDER BY CASE WHEN dueAt IS NULL THEN 1 ELSE 0 END, dueAt, createdAt DESC")
    fun observeAll(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE status = 'active' AND deleted = 0 ORDER BY CASE WHEN dueAt IS NULL THEN 1 ELSE 0 END, dueAt, createdAt DESC LIMIT :limit")
    fun observeActive(limit: Int): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun get(id: Long): TodoEntity?

    @Query("SELECT * FROM todos WHERE dedupeKey = :key")
    suspend fun byDedupeKey(key: String): TodoEntity?

    @Query("SELECT COUNT(*) FROM todos WHERE status IN ('active', 'done') AND deleted = 0")
    suspend fun countListed(): Int

    @Query("SELECT * FROM todos")
    suspend fun all(): List<TodoEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(todo: TodoEntity): Long

    @Update
    suspend fun update(todo: TodoEntity)

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun delete(id: Long)

    /** Done 30+ days ago and dismissed 30+ days ago go away (dismissed ones only stop repeats). */
    @Query("DELETE FROM todos WHERE dirty = 0 AND ((status = 'done' AND doneAt < :before) OR (status = 'dismissed' AND createdAt < :before))")
    suspend fun deleteOld(before: Long): Int

    // --- Google Tasks sync ---

    /** Everything the next sync has to push: changed rows, and active/done ones never synced. */
    @Query("SELECT * FROM todos WHERE dirty = 1 OR (remoteId IS NULL AND status IN ('active', 'done') AND deleted = 0)")
    suspend fun toPush(): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE remoteId = :remoteId LIMIT 1")
    suspend fun byRemoteId(remoteId: String): TodoEntity?

    @Query("SELECT * FROM todos WHERE remoteId IS NOT NULL")
    suspend fun synced(): List<TodoEntity>

    /** Disconnecting keeps your to-dos on the phone, just not linked to Google Tasks. */
    @Query("UPDATE todos SET remoteId = NULL, remoteUpdated = NULL, dirty = 0")
    suspend fun unlinkAll()

    @Query("DELETE FROM todos WHERE deleted = 1 AND remoteId IS NULL")
    suspend fun purgeDeletedLocal()

    @Query("SELECT * FROM todo_patterns WHERE patternKey = :key")
    suspend fun pattern(key: String): TodoPatternEntity?

    /** Only the old Suggested list wrote these; tests still do. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPattern(p: TodoPatternEntity)
}

@Dao
interface ModeDao {
    @Query("SELECT * FROM modes ORDER BY sortOrder, id")
    fun observeModes(): Flow<List<ModeEntity>>

    @Query("SELECT * FROM mode_rules ORDER BY id")
    fun observeRules(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM modes ORDER BY sortOrder, id")
    suspend fun modes(): List<ModeEntity>

    @Query("SELECT * FROM mode_rules ORDER BY id")
    suspend fun rules(): List<RuleEntity>

    @Query("SELECT COUNT(*) FROM modes")
    suspend fun count(): Int

    @Insert
    suspend fun insertMode(mode: ModeEntity): Long

    @Update
    suspend fun updateMode(mode: ModeEntity)

    /** Use ModeRepository.deleteMode, which also removes the rules (don't rely on SQLite foreign keys being on). */
    @Query("DELETE FROM modes WHERE id = :id AND isDefault = 0")
    suspend fun deleteModeRow(id: Long): Int

    @Query("DELETE FROM mode_rules WHERE modeId = :modeId AND modeId IN (SELECT id FROM modes WHERE isDefault = 0)")
    suspend fun deleteRulesForMode(modeId: Long)

    @Insert
    suspend fun insertRule(rule: RuleEntity): Long

    @Update
    suspend fun updateRule(rule: RuleEntity)

    @Query("DELETE FROM mode_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)

    @Query("DELETE FROM mode_rules")
    suspend fun deleteAllRules()

    @Query("DELETE FROM modes")
    suspend fun deleteAllModes()
}

@Dao
interface IdeaDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(idea: CalendarIdeaEntity): Long

    @Update
    suspend fun update(idea: CalendarIdeaEntity)

    @Query("SELECT * FROM calendar_ideas WHERE id = :id")
    suspend fun get(id: Long): CalendarIdeaEntity?

    @Query("SELECT * FROM calendar_ideas WHERE dedupeKey = :key")
    suspend fun byDedupeKey(key: String): CalendarIdeaEntity?

    @Query("SELECT * FROM calendar_ideas WHERE status = 'review' ORDER BY CASE WHEN startAt IS NULL THEN 1 ELSE 0 END, startAt, createdAt DESC")
    fun observeReview(): Flow<List<CalendarIdeaEntity>>

    @Query("SELECT COUNT(*) FROM calendar_ideas WHERE status = 'review'")
    fun observeReviewCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM calendar_ideas WHERE status = 'checking'")
    fun observeCheckingCount(): Flow<Int>

    @Query("SELECT * FROM calendar_ideas WHERE status IN ('skipped', 'already') AND COALESCE(decidedAt, createdAt) >= :since ORDER BY COALESCE(decidedAt, createdAt) DESC LIMIT 100")
    fun observeSkipped(since: Long): Flow<List<CalendarIdeaEntity>>

    @Query("SELECT * FROM calendar_ideas WHERE createdAt >= :since ORDER BY createdAt DESC LIMIT 200")
    suspend fun recent(since: Long): List<CalendarIdeaEntity>

    /** Ideas still open whose time is within [from, to], to merge copies from two sources. */
    @Query("SELECT * FROM calendar_ideas WHERE status IN ('review', 'checking', 'added', 'task') AND startAt BETWEEN :from AND :to")
    suspend fun around(from: Long, to: Long): List<CalendarIdeaEntity>

    /** Waiting cards whose event has passed disappear on their own. */
    @Query("UPDATE calendar_ideas SET status = 'expired', decidedAt = :now WHERE status IN ('review', 'checking') AND kind = 'event' AND COALESCE(endAt, startAt) < :now")
    suspend fun expirePassed(now: Long): Int

    @Query("DELETE FROM calendar_ideas WHERE createdAt < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("SELECT * FROM calendar_ideas WHERE autoAdded = 1 AND status = 'added' ORDER BY decidedAt DESC LIMIT 1")
    fun observeLastAutoAdded(): Flow<CalendarIdeaEntity?>

    /** Everything that's waiting, or being checked first. */
    @Query("SELECT * FROM calendar_ideas WHERE status IN ('review', 'checking') ORDER BY createdAt")
    suspend fun waiting(): List<CalendarIdeaEntity>

    /** What's waiting from one chat, newest first. */
    @Query("SELECT * FROM calendar_ideas WHERE sourceKey = :sourceKey AND status IN ('review', 'checking') AND createdAt >= :since ORDER BY COALESCE(messageAt, createdAt) DESC")
    suspend fun waitingFrom(sourceKey: String, since: Long): List<CalendarIdeaEntity>

    /** Nobody checked these in time: show them as they are. */
    @Query("UPDATE calendar_ideas SET status = 'review' WHERE status = 'checking' AND createdAt < :before")
    suspend fun showUnchecked(before: Long): Int

    /** Cards from before December 31, which the old reading made. */
    @Query("SELECT * FROM calendar_ideas WHERE status = 'review' AND sort IS NULL LIMIT 200")
    suspend fun oldReadings(): List<CalendarIdeaEntity>

    /** A chat that isn't read anymore: what's waiting from it goes under Skipped. */
    @Query("UPDATE calendar_ideas SET status = 'skipped', reason = :reason, decidedAt = :now WHERE (sourceKey = :place OR place = :place) AND status IN ('review', 'checking')")
    suspend fun dropWaitingFrom(place: String, reason: String, now: Long): Int

    @Query("UPDATE calendar_ideas SET status = 'review', reason = NULL, decidedAt = NULL WHERE (sourceKey = :place OR place = :place) AND status = 'skipped' AND reason = :reason")
    suspend fun bringBackFrom(place: String, reason: String): Int

    /** Ideas still on the rules' guess that the model hasn't read yet (the ones you can't see yet first). */
    @Query("SELECT * FROM calendar_ideas WHERE status IN ('review', 'checking') AND byModel = 0 AND fromShare = 0 AND feedItemId IS NOT NULL ORDER BY CASE WHEN status = 'checking' THEN 0 ELSE 1 END, createdAt LIMIT :limit")
    suspend fun pendingForModel(limit: Int): List<CalendarIdeaEntity>

    /** For Share status: how many of each kind, and what became of them. Reasons can quote you, so only their kind leaves the query. */
    @Query(
        "SELECT sort, kind, status, CASE WHEN status != 'skipped' THEN '' WHEN reason LIKE 'You said no to%' THEN 'no' WHEN reason LIKE 'You said: %' THEN 'explained' " +
            "WHEN reason LIKE 'The AI%' THEN 'ai' WHEN reason LIKE '%read again' OR reason = 'It was here twice' THEN 'read_again' WHEN reason LIKE 'You said not to read%' THEN 'not_read' ELSE 'other' END AS why, " +
            "COUNT(*) AS n FROM calendar_ideas WHERE createdAt >= :since AND sourceKey NOT LIKE 'sample|%' GROUP BY sort, kind, status, why",
    )
    suspend fun countsSince(since: Long): List<IdeaCount>

    @Query("DELETE FROM calendar_ideas WHERE sourceKey LIKE 'sample|%'")
    suspend fun deleteSamples(): Int

    @Query("DELETE FROM calendar_ideas")
    suspend fun deleteAll()
}
