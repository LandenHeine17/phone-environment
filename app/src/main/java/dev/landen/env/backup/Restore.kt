package dev.landen.env.backup

import android.content.ContentResolver
import androidx.room.withTransaction
import dev.landen.env.core.AppContainer
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.TodoEntity
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.modes.ModeRepository
import dev.landen.env.todo.TodoRepository

/**
 * Puts a backup back. Modes and to-dos go in as one step in the database: either all of them are
 * there or nothing changed. The small settings after that are each tried on their own, and any that
 * didn't make it are named instead of claiming that nothing happened.
 */
object Restore {
    data class Done(val todosAdded: Int, val missed: List<String>)

    suspend fun run(c: AppContainer, b: Backup, resolver: ContentResolver): Done {
        val added = storage(c.database(), c.modeRepository, c.looks, b, resolver)
        val missed = ArrayList<String>()
        fun part(name: String, block: () -> Unit) {
            runCatching(block).onFailure { missed += name }
        }
        part("the current mode") { c.modes.choose(null) }
        if (b.feedback.isNotEmpty()) part("feedback notes") { c.feedback.merge(b.feedback) }
        b.roomLayout?.let { layout -> part("the room map") { c.settings.update { it.copy(roomLayout = layout) } } }
        part("your notes") {
            c.notes.merge(b.notes)
            b.notesPage?.let { c.notes.mergePage(it) }
        }
        b.screens?.let { part("pictures on other screens") { c.looks.setScreens(it) } }
        // Apps come back; widgets only if this is the same install (Android gives new installs new widget ids).
        b.appGrid?.let { grid -> part("the Apps room") { c.settings.update { it.copy(appGrid = grid) } } }
        if (b.learned.isNotEmpty()) part("what the Feed learned") {
            c.settings.update { s ->
                val mine = s.learnedRules.filterNot { r -> b.learned.any { it.sameTarget(r) } }
                s.copy(learnedRules = (b.learned + mine).distinctBy { it.id })
            }
        }
        if (b.tastes.isNotEmpty()) part("what you explained in Review") { c.tastes.restore(b.tastes) }
        b.panelHidden?.let { apps -> part("what's hidden from Samsung's bar") { c.settings.update { it.copy(panelHidden = apps) } } }
        if (b.alarms.isNotEmpty()) part("your alarms") { c.alarms.now { now, zone -> restore(b.alarms, b.codes, now, zone) } }
        return Done(added, missed)
    }

    /** The database half, plus each mode's look, which follows its mode to the new id. Returns how many to-dos were added. */
    suspend fun storage(db: EnvDatabase, modes: ModeRepository, looks: ModeLooksStore, b: Backup, resolver: ContentResolver): Int {
        val before = modes.modes()
        var added = 0
        val newIds = db.withTransaction {
            val ids = modes.replaceAll(b.modes, b.rules)
            b.todos.forEach { t -> if (db.todos().insert(t.toEntity()) > 0) added++ }
            ids
        }
        // Older backups have no looks in them, so a mode with the same name keeps the look it has now.
        val sameName = before.associateBy { it.name.trim().lowercase() }
        b.modes.forEach { m ->
            val id = newIds[m.id] ?: return@forEach
            val old = sameName[m.name.trim().lowercase()]?.id
            val look = b.looks[m.id] ?: old?.let { looks.looks.value[it] }
            runCatching { look?.let { looks.set(id, it) } }
        }
        before.forEach { m -> if (m.id !in newIds.values) runCatching { looks.forget(m.id, resolver) } }
        // Photos stay on the phone, so a photo background from another phone falls back to the wallpaper.
        b.background?.let { runCatching { looks.setBackground(looks.withoutMissingPicture(ModeLooksStore.BACKGROUND, it)) } }
        return added
    }

    private fun BackupTodo.toEntity() = TodoEntity(
        title = title,
        dueAt = dueAt,
        hasTime = hasTime,
        datePhrase = null,
        sourceFeedItemId = null,
        sourcePackage = null,
        patternKey = null,
        origin = TodoRepository.ORIGIN_MANUAL,
        status = if (done) TodoRepository.STATUS_DONE else TodoRepository.STATUS_ACTIVE,
        createdAt = createdAt,
        doneAt = doneAt,
        // Same key as when you typed it, so restoring twice (or onto the same phone) does not double up.
        dedupeKey = "manual|$createdAt|${title.hashCode()}",
    )
}
