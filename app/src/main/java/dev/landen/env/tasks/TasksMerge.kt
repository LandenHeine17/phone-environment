package dev.landen.env.tasks

import dev.landen.env.data.TodoEntity
import dev.landen.env.ideas.IdeaTime
import dev.landen.env.todo.TodoRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One task in your "Phone Env" Google Tasks list, as the API returns it. */
data class RemoteTask(
    val id: String,
    val title: String,
    /** Google Tasks keeps only the date (the time part is always midnight UTC). */
    val due: LocalDate?,
    val completed: Boolean,
    /** Its `updated` time. */
    val updated: Long,
    val deleted: Boolean = false,
)

/** What to send for one to-do. */
data class TaskBody(val title: String, val notes: String?, val due: String?, val completed: Boolean)

/**
 * The sync rules, as plain Kotlin so they're unit tested. The phone's copy is the "last backup":
 * with no connection the To-do room keeps working and the changes go up next time.
 *
 *  - A to-do you changed on the phone (dirty) wins: it's pushed right after the pull.
 *  - Otherwise Google's copy wins (you edited it on your laptop).
 *  - A new task in the list shows up in To-do; a completed one you never had stays out.
 *  - A synced to-do whose task is gone from the list is removed here too (only after a full read).
 *  - A to-do made on the phone before you connected, with the same words as a task in the list,
 *    links to that task instead of making a second one (also covers restoring a backup).
 */
object TasksMerge {
    sealed interface Step {
        data class Update(val todo: TodoEntity) : Step
        data class Insert(val todo: TodoEntity) : Step
        data class Delete(val id: Long) : Step
    }

    fun pull(locals: List<TodoEntity>, remotes: List<RemoteTask>, fullList: Boolean, zone: ZoneId, now: Long): List<Step> {
        val steps = mutableListOf<Step>()
        val byRemote = locals.filter { it.remoteId != null }.associateBy { it.remoteId!! }
        val unlinked = locals.filter { it.remoteId == null && !it.deleted && it.status in LIVE }.toMutableList()
        val seen = HashSet<String>()
        for (r in remotes) {
            seen += r.id
            val local = byRemote[r.id]
            if (local != null) {
                if (r.deleted) { steps += Step.Delete(local.id); continue }
                if (local.dirty) continue
                val next = apply(local, r, zone)
                if (next != local) steps += Step.Update(next)
                continue
            }
            if (r.deleted || r.completed || r.title.isBlank()) continue
            val twin = unlinked.firstOrNull { same(it.title, r.title) }
            if (twin != null) {
                unlinked -= twin
                // Linked; still dirty, so the phone's version (due date, done) goes up next.
                steps += Step.Update(twin.copy(remoteId = r.id, remoteUpdated = r.updated, dirty = true))
                continue
            }
            steps += Step.Insert(fromRemote(r, zone, now))
        }
        if (fullList) {
            byRemote.values.filter { it.remoteId !in seen && !it.dirty }.forEach { steps += Step.Delete(it.id) }
        }
        return steps
    }

    /** Google's copy onto the phone's row. Keeps the time of day when the date didn't change. */
    fun apply(local: TodoEntity, r: RemoteTask, zone: ZoneId): TodoEntity {
        val localDate = local.dueAt?.let { IdeaTime.day(it, local.hasTime, zone) }
        val (dueAt, hasTime) = when {
            r.due == null -> null to false
            r.due == localDate -> local.dueAt to local.hasTime
            else -> endOfDay(r.due, zone) to false
        }
        val status = if (r.completed) TodoRepository.STATUS_DONE else TodoRepository.STATUS_ACTIVE
        return local.copy(
            title = r.title.trim().take(200).ifEmpty { local.title },
            dueAt = dueAt,
            hasTime = hasTime,
            datePhrase = if (dueAt == local.dueAt) local.datePhrase else null,
            status = status,
            doneAt = if (r.completed) (local.doneAt ?: r.updated) else null,
            remoteUpdated = r.updated,
        )
    }

    fun fromRemote(r: RemoteTask, zone: ZoneId, now: Long): TodoEntity = TodoEntity(
        title = r.title.trim().take(200),
        dueAt = r.due?.let { endOfDay(it, zone) },
        hasTime = false,
        datePhrase = null,
        sourceFeedItemId = null,
        sourcePackage = null,
        patternKey = null,
        origin = ORIGIN_TASKS,
        status = TodoRepository.STATUS_ACTIVE,
        createdAt = now,
        doneAt = null,
        dedupeKey = "tasks|${r.id}",
        remoteId = r.id,
        remoteUpdated = r.updated,
    )

    /** The phone's to-do as a Google Tasks body. A time of day goes in the notes, since Tasks keeps only the date. */
    fun toRemote(t: TodoEntity, zone: ZoneId): TaskBody {
        val at = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
        return TaskBody(
            title = t.title,
            notes = if (at != null && t.hasTime) "Due at ${TIME.format(at)} (from Phone Env)" else null,
            due = t.dueAt?.let { "${IdeaTime.day(it, t.hasTime, zone)}T00:00:00.000Z" },
            completed = t.status == TodoRepository.STATUS_DONE,
        )
    }

    /** "2026-12-22T00:00:00.000Z" → Dec 22. */
    fun parseDue(s: String?): LocalDate? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }

    fun parseTime(s: String?): Long = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    private fun endOfDay(d: LocalDate, zone: ZoneId): Long =
        ZonedDateTime.of(d, LocalTime.of(23, 59), zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()

    private fun same(a: String, b: String): Boolean = norm(a) == norm(b)
    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private val LIVE = setOf(TodoRepository.STATUS_ACTIVE, TodoRepository.STATUS_DONE)
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    const val ORIGIN_TASKS = "tasks"
}
