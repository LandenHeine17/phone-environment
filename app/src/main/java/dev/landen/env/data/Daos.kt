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
    fun observeMessages(id: Long, limit: Int = 30): Flow<List<FeedMessageEntity>>

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE lastKey = :key")
    suspend fun markReadByKey(key: String)

    @Query("UPDATE feed_items SET unreadCount = 0 WHERE isDismissed = 0")
    suspend fun markAllRead()

    @Query("UPDATE feed_items SET isDismissed = 1, dismissedAt = :now, unreadCount = 0 WHERE id = :id")
    suspend fun dismiss(id: Long, now: Long)

    @Query("UPDATE feed_items SET isDismissed = 0, dismissedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE feed_items SET originalCleared = 1 WHERE id = :id")
    suspend fun markOriginalCleared(id: Long)

    @Query("UPDATE feed_items SET section = :section WHERE packageName = :pkg AND (:sender IS NULL OR LOWER(sender) = LOWER(:sender) OR LOWER(title) = LOWER(:sender))")
    suspend fun resection(pkg: String, sender: String?, section: String)

    @Query("DELETE FROM feed_items WHERE latestTime < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM feed_items WHERE isSample = 1")
    suspend fun deleteSamples()

    @Query("DELETE FROM feed_items")
    suspend fun deleteAll()
}
