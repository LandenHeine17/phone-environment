package dev.landen.env.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RawNotificationEntity::class, FeedItemEntity::class, FeedMessageEntity::class, TodoEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class EnvDatabase : RoomDatabase() {
    abstract fun raw(): RawDao
    abstract fun feed(): FeedDao

    companion object {
        /** Never opened on Home's startup path. Destructive migrations until M8 (wipes data on schema change). */
        fun build(context: Context): EnvDatabase =
            Room.databaseBuilder(context.applicationContext, EnvDatabase::class.java, "env.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
