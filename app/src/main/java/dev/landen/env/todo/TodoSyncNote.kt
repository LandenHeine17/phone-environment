package dev.landen.env.todo

import dev.landen.env.tasks.TasksState
import java.text.DateFormat
import java.util.Date

/** The one line To-do shows about Google Tasks, only when something's off. */
object TodoSyncNote {
    fun of(s: TasksState, now: Long): String? {
        if (!s.on || s.syncing) return null
        val copy = if (s.syncedAt > 0) "Offline copy from ${when_(s.syncedAt, now)}." else "Not synced with Google Tasks yet."
        return when {
            s.needsReconnect -> "Google Tasks needs you to reconnect (Settings → Calendar and to-dos → Google Tasks). $copy"
            s.error != null -> "${s.error} $copy"
            s.syncedAt > 0 && now - s.syncedAt > 24 * 60 * 60_000L -> "Google Tasks hasn't synced in a day. $copy"
            else -> null
        }
    }

    private fun when_(t: Long, now: Long): String {
        val sameDay = now - t < 20 * 60 * 60_000L
        val f = if (sameDay) DateFormat.getTimeInstance(DateFormat.SHORT) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        return f.format(Date(t))
    }
}
