package dev.landen.env.todo

import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.TodoEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Your to-do list: what you typed or said, what you said yes to in Review, and due dates from Canvas.
 * Suggestions aren't here: they wait in Review ([dev.landen.env.ideas.IdeasRepository]).
 */
class TodoRepository(
    private val db: suspend () -> EnvDatabase,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    /** Called after any change you make, so Google Tasks gets it soon (no-op when not connected). */
    var onChanged: () -> Unit = {}

    fun observeAll(): Flow<List<TodoEntity>> = flow { emitAll(db().todos().observeAll()) }
    fun observeActive(limit: Int): Flow<List<TodoEntity>> = flow { emitAll(db().todos().observeActive(limit)) }

    /** A Canvas notification with a due date in it. Returns the new to-do's id, or null. */
    suspend fun addCanvasDue(course: String?, text: String, postTime: Long, feedItemId: Long?): Long? {
        val s = TodoDetector.canvas(course, text, postTime, zone()) ?: return null
        val dao = db().todos()
        val key = dedupeKey(TodoDetector.CANVAS, s.title, s.dueAt)
        if (dao.byDedupeKey(key) != null) return null
        return dao.insert(
            TodoEntity(
                title = s.title,
                dueAt = s.dueAt,
                hasTime = s.hasTime,
                datePhrase = s.datePhrase,
                sourceFeedItemId = feedItemId,
                sourcePackage = TodoDetector.CANVAS,
                patternKey = null,
                origin = ORIGIN_CANVAS,
                status = STATUS_ACTIVE,
                createdAt = System.currentTimeMillis(),
                doneAt = null,
                dedupeKey = key,
            ),
        ).takeIf { it > 0 }?.also { onChanged() }
    }

    /** Dropped by hand often enough in the old Suggested list that it stays quiet. */
    suspend fun wasMuted(packageName: String, text: String): Boolean {
        val p = TodoLearning.key(packageName, text)?.let { db().todos().pattern(it) } ?: return false
        return TodoLearning.isMuted(p.accepted, p.dismissed)
    }

    /** Quick add: "buy batteries friday" gets Friday as its due date. */
    suspend fun addManual(text: String, feedItemId: Long? = null, sourcePackage: String? = null): Long? {
        val title = text.trim().take(200)
        if (title.isEmpty()) return null
        val parsed = DateParser.parse(title, ZonedDateTime.now(zone()))
        val now = System.currentTimeMillis()
        return db().todos().insert(
            TodoEntity(
                title = title,
                dueAt = parsed?.at?.toInstant()?.toEpochMilli(),
                hasTime = parsed?.hasTime == true,
                datePhrase = parsed?.phrase,
                sourceFeedItemId = feedItemId,
                sourcePackage = sourcePackage,
                patternKey = null,
                origin = ORIGIN_MANUAL,
                status = STATUS_ACTIVE,
                createdAt = now,
                doneAt = null,
                dedupeKey = "manual|$now|${title.hashCode()}",
            ),
        ).takeIf { it > 0 }.also { onChanged() }
    }

    /** A task you okayed in Review (or one added on its own). Goes straight to Active. */
    suspend fun addFromIdea(title: String, dueAt: Long?, hasTime: Boolean, datePhrase: String?, sourcePackage: String?, feedItemId: Long?): Long? {
        val clean = title.trim().take(200)
        if (clean.isEmpty()) return null
        val key = "idea|" + dedupeKey(sourcePackage ?: "-", clean, dueAt)
        val dao = db().todos()
        dao.byDedupeKey(key)?.let { return it.id }
        return dao.insert(
            TodoEntity(
                title = clean,
                dueAt = dueAt,
                hasTime = hasTime,
                datePhrase = datePhrase,
                sourceFeedItemId = feedItemId,
                sourcePackage = sourcePackage,
                patternKey = null,
                origin = ORIGIN_IDEA,
                status = STATUS_ACTIVE,
                createdAt = System.currentTimeMillis(),
                doneAt = null,
                dedupeKey = key,
            ),
        ).takeIf { it > 0 }.also { onChanged() }
    }

    suspend fun setDone(id: Long, done: Boolean) {
        val dao = db().todos()
        val t = dao.get(id) ?: return
        dao.update(t.copy(status = if (done) STATUS_DONE else STATUS_ACTIVE, doneAt = if (done) System.currentTimeMillis() else null, dirty = true))
        onChanged()
    }

    /** A to-do that's in Google Tasks is only marked deleted here until the next sync deletes it there too. */
    suspend fun delete(id: Long) {
        val dao = db().todos()
        val t = dao.get(id) ?: return
        if (t.remoteId == null) dao.delete(id) else dao.update(t.copy(deleted = true, dirty = true))
        onChanged()
    }

    suspend fun rename(id: Long, title: String) {
        val dao = db().todos()
        val t = dao.get(id) ?: return
        val clean = title.trim().take(200)
        if (clean.isNotEmpty()) { dao.update(t.copy(title = clean, dirty = true)); onChanged() }
    }

    /** New due date from the date picker. Keeps the time of day if there was one, else end of day. */
    suspend fun setDueDate(id: Long, date: java.time.LocalDate?) {
        val dao = db().todos()
        val t = dao.get(id) ?: return
        if (date == null) {
            dao.update(t.copy(dueAt = null, hasTime = false, datePhrase = null, dirty = true))
            onChanged()
            return
        }
        val z = zone()
        val time = if (t.hasTime && t.dueAt != null) {
            java.time.Instant.ofEpochMilli(t.dueAt).atZone(z).toLocalTime()
        } else LocalTime.of(23, 59)
        val at = ZonedDateTime.of(date, time, z).withLaterOffsetAtOverlap()
        dao.update(t.copy(dueAt = at.toInstant().toEpochMilli(), datePhrase = null, dirty = true))
        onChanged()
    }

    suspend fun get(id: Long): TodoEntity? = db().todos().get(id)

    suspend fun cleanup(now: Long = System.currentTimeMillis()) {
        db().todos().deleteOld(now - 30 * 24 * 60 * 60_000L)
    }

    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_DONE = "done"
        const val STATUS_DISMISSED = "dismissed"
        const val ORIGIN_MANUAL = "manual"
        const val ORIGIN_SUGGESTED = "suggested"
        const val ORIGIN_CANVAS = "canvas"
        const val ORIGIN_IDEA = "idea"

        /** Same app + same words + same minute = the same task (re-posts, edits, reconnects). */
        fun dedupeKey(pkg: String, title: String, dueAt: Long?): String {
            val words = title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            return "$pkg|$words|${dueAt?.div(60_000) ?: "-"}"
        }
    }
}
