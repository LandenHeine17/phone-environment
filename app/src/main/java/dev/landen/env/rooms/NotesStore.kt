package dev.landen.env.rooms

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** One note. Its first line is its title when there's more under it. */
data class Note(
    val id: Long,
    val text: String,
    val created: Long,
    val edited: Long = created,
    val pinned: Boolean = false,
    /** When you deleted it, or 0. Deleted notes wait [NotesStore.KEEP_DELETED_DAYS] days. */
    val deleted: Long = 0,
    /** Keep was opened to move it there, and you haven't said yet whether it arrived. */
    val moving: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("created", created).put("edited", edited).also {
        if (pinned) it.put("pinned", true)
        if (deleted > 0) it.put("deleted", deleted)
        if (moving) it.put("moving", true)
    }

    companion object {
        fun fromJson(o: JSONObject): Note? {
            val id = o.optLong("id")
            val text = o.optString("text").take(NotesStore.MAX)
            if (id <= 0 || text.isBlank()) return null
            val created = o.optLong("created", id)
            return Note(id, text, created, o.optLong("edited", created), o.optBoolean("pinned"), o.optLong("deleted"), o.optBoolean("moving"))
        }
    }
}

/** The ones on the page: pinned first, then the one you touched last. */
fun List<Note>.onPage(): List<Note> = filter { it.deleted == 0L && it.text.isNotBlank() }.sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.edited })

fun List<Note>.inTrash(): List<Note> = filter { it.deleted > 0 && it.text.isNotBlank() }.sortedByDescending { it.deleted }

/** Every word you typed, anywhere in the note. */
fun List<Note>.matching(query: String): List<Note> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return if (words.isEmpty()) this else filter { n -> words.all { n.text.contains(it, ignoreCase = true) } }
}

/**
 * Your notes, on this phone and in your backups. Each note is its own line in a small file (never the
 * database), so a problem with one can't take the others with it. Every change is saved as you make it.
 */
class NotesStore(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.getSharedPreferences("env_notes", Context.MODE_PRIVATE)
    private val _notes = MutableStateFlow(load())
    /** All of them, deleted ones too: see [onPage] and [inTrash]. */
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    fun get(id: Long): Note? = _notes.value.firstOrNull { it.id == id }

    /** A finished note (spoken, or typed in the box). Null when there's nothing in it. */
    fun add(raw: String): Note? = raw.trim().ifEmpty { null }?.let(::start)

    /** A note you're still writing: kept exactly as typed. */
    @Synchronized
    fun start(raw: String): Note {
        val at = now()
        val id = maxOf(at, (_notes.value.maxOfOrNull { it.id } ?: 0) + 1)
        return Note(id, raw.take(MAX), created = at).also { put(it) }
    }

    fun edit(id: Long, text: String) = change(id) { if (it.text == text) it else it.copy(text = text.take(MAX), edited = now()) }
    fun pin(id: Long, on: Boolean) = change(id) { it.copy(pinned = on) }
    fun moving(id: Long, on: Boolean) = change(id) { it.copy(moving = on) }
    fun delete(id: Long) = change(id) { it.copy(deleted = now(), moving = false) }
    fun restore(id: Long) = change(id) { it.copy(deleted = 0) }

    /** Gone for good. */
    @Synchronized
    fun forget(id: Long) {
        _notes.value = _notes.value.filter { it.id != id }
        prefs.edit { remove(KEY + id) }
    }

    fun emptyTrash() = _notes.value.inTrash().forEach { forget(it.id) }

    /** You left a note with nothing in it. */
    fun forgetIfBlank(id: Long) {
        if (get(id)?.text?.isBlank() == true) forget(id)
    }

    /**
     * From a backup. Nothing you have is replaced by something older: a note that's still here stays unless
     * the backup's copy was changed later, and the same words never come in twice.
     */
    @Synchronized
    fun merge(restored: List<Note>) {
        for (n in restored) {
            val mine = get(n.id)
            when {
                mine != null && mine.deleted == 0L && mine.edited >= n.edited -> Unit
                _notes.value.any { it.id != n.id && it.deleted == 0L && it.text.trim() == n.text.trim() } -> Unit
                else -> put(n.copy(deleted = 0, moving = false))
            }
        }
    }

    /** The one page of notes in a backup from before Dec 23. */
    fun mergePage(page: String) {
        val t = page.trim()
        if (t.isNotEmpty() && _notes.value.none { it.deleted == 0L && it.text.contains(t) }) add(t)
    }

    @Synchronized
    private fun change(id: Long, block: (Note) -> Note) {
        val old = get(id) ?: return
        val next = block(old)
        if (next != old) put(next)
    }

    private fun put(n: Note) {
        _notes.value = _notes.value.filter { it.id != n.id } + n
        prefs.edit { putString(KEY + n.id, n.toJson().toString()) }
    }

    private fun load(): List<Note> {
        val at = now()
        val list = prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith(KEY) || k.removePrefix(KEY).toLongOrNull() == null) return@mapNotNull null
            runCatching { Note.fromJson(JSONObject(v as String)) }.getOrNull()
        }.toMutableList()
        val old = list.filter { it.deleted > 0 && at - it.deleted > KEEP_DELETED_DAYS * 86_400_000L }
        list -= old.toSet()
        // Notes used to be one page. What you wrote there is your first note now.
        val page = prefs.getString(PAGE, null)
        val first = page?.trim()?.ifEmpty { null }?.let { Note(at, it.take(MAX), created = at) }
        if (page != null || old.isNotEmpty()) prefs.edit(commit = true) {
            old.forEach { remove(KEY + it.id) }
            first?.let { putString(KEY + it.id, it.toJson().toString()) }
            remove(PAGE)
        }
        return list + listOfNotNull(first)
    }

    companion object {
        private const val KEY = "note_"
        private const val PAGE = "notes"
        const val MAX = 50_000
        const val KEEP_DELETED_DAYS = 30
    }
}
