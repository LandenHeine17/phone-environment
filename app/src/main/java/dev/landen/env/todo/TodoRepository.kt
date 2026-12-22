package dev.landen.env.todo

import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.TodoEntity
import dev.landen.env.data.TodoPatternEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * To-dos: your own, plus ones suggested from notifications. Suggestions wait for a check or an X;
 * Canvas due dates go straight to Active. Dismissing the same kind of suggestion a few times
 * (same app + same task word) stops it being suggested.
 */
class TodoRepository(
    private val db: suspend () -> EnvDatabase,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    /** M14: called after any change you make, so Google Tasks gets it soon (no-op when not connected). */
    var onChanged: () -> Unit = {}

    fun observeAll(): Flow<List<TodoEntity>> = flow { emitAll(db().todos().observeAll()) }
    fun observeActive(limit: Int): Flow<List<TodoEntity>> = flow { emitAll(db().todos().observeActive(limit)) }
    fun observeSuggestedCount(): Flow<Int> = flow { emitAll(db().todos().observeSuggestedCount()) }

    /** Runs on every new notification message. Returns the new to-do's id, or null. */
    suspend fun consider(input: DetectInput, feedItemId: Long?): Long? {
        val s = TodoDetector.detect(input, zone()) ?: return null
        val dao = db().todos()
        if (!s.autoAdd) {
            val p = dao.pattern(s.patternKey)
            if (p != null && TodoLearning.isMuted(p.accepted, p.dismissed)) return null
        }
        val key = dedupeKey(input.packageName, s.title, s.dueAt)
        if (dao.byDedupeKey(key) != null) return null
        val id = dao.insert(
            TodoEntity(
                title = s.title,
                dueAt = s.dueAt,
                hasTime = s.hasTime,
                datePhrase = s.datePhrase,
                sourceFeedItemId = feedItemId,
                sourcePackage = input.packageName,
                patternKey = s.patternKey,
                origin = if (s.autoAdd) ORIGIN_CANVAS else ORIGIN_SUGGESTED,
                status = if (s.autoAdd) STATUS_ACTIVE else STATUS_SUGGESTED,
                createdAt = System.currentTimeMillis(),
                doneAt = null,
                dedupeKey = key,
            ),
        )
        return id.takeIf { it > 0 }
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

    /** M12: a task you okayed in Review (or one added on its own). Goes straight to Active. */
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

    suspend fun accept(id: Long) = changeSuggestion(id, accepted = true)
    suspend fun dismissSuggestion(id: Long) = changeSuggestion(id, accepted = false)

    private suspend fun changeSuggestion(id: Long, accepted: Boolean) {
        val dao = db().todos()
        val t = dao.get(id) ?: return
        if (t.status != STATUS_SUGGESTED) return
        dao.update(t.copy(status = if (accepted) STATUS_ACTIVE else STATUS_DISMISSED, dirty = true))
        onChanged()
        t.patternKey?.let { key ->
            val p = dao.pattern(key) ?: TodoPatternEntity(key, 0, 0)
            dao.putPattern(if (accepted) p.copy(accepted = p.accepted + 1) else p.copy(dismissed = p.dismissed + 1))
        }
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
        const val STATUS_SUGGESTED = "suggested"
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
