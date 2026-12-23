package dev.landen.env.rooms

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One note on its way to Keep. [handed] = Keep was opened with it (whether it was saved there, only Keep knows). */
data class NoteOut(val id: Long, val text: String, val handed: Boolean)

/**
 * What the Notes room keeps on the phone. Your notes themselves live in Google Keep; this holds a copy
 * of what was lately handed over, so nothing is lost if Keep wasn't there or you backed out of it, and
 * the page you wrote here before Keep ([text]) until you move or delete it.
 */
class NotesStore(context: Context) {
    private val prefs = context.getSharedPreferences("env_notes", Context.MODE_PRIVATE)
    private val _text = MutableStateFlow(prefs.getString(KEY, "").orEmpty())
    /** The old scratchpad. */
    val text: StateFlow<String> = _text.asStateFlow()

    private val _out = MutableStateFlow(decode(prefs.getString(OUT, null)))
    /** Newest first. */
    val out: StateFlow<List<NoteOut>> = _out.asStateFlow()

    /** The Keep widget in the room, or 0. */
    var widgetId: Int
        get() = prefs.getInt(WIDGET, 0)
        set(v) = prefs.edit { putInt(WIDGET, v) }

    fun set(value: String) {
        val v = value.take(MAX)
        _text.value = v
        prefs.edit { putString(KEY, v) }
    }

    /** From a backup: your notes are added under what's already here, never replaced. */
    fun merge(restored: String) {
        // The same page plus a few notes: only the new part is added.
        val mine = _text.value.trim()
        val r = restored.trim().let { if (mine.isNotEmpty() && it.startsWith(mine)) it.removePrefix(mine).trim() else it }
        if (r.isEmpty() || _text.value.contains(r)) return
        set(if (_text.value.isBlank()) r else _text.value.trimEnd() + "\n\n" + r)
    }

    /** What a backup should hold: the old page and anything that hasn't been to Keep. */
    fun forBackup(): String =
        (listOf(_text.value.trim()) + _out.value.filter { !it.handed }.reversed().map { it.text }).filter { it.isNotEmpty() }.joinToString("\n\n")

    /** Kept before Keep is opened, so the words are safe whatever happens next. Null when there's nothing in it. */
    fun add(raw: String): NoteOut? {
        val t = raw.trim().take(MAX)
        if (t.isEmpty()) return null
        val id = maxOf(System.currentTimeMillis(), (_out.value.maxOfOrNull { it.id } ?: 0) + 1)
        return NoteOut(id, t, handed = false).also { save(listOf(it) + _out.value) }
    }

    fun handed(id: Long) = save(_out.value.map { if (it.id == id) it.copy(handed = true) else it })

    fun remove(id: Long) = save(_out.value.filter { it.id != id })

    private fun save(list: List<NoteOut>) {
        // Only the last few that went to Keep stay here; ones that didn't are never dropped.
        val old = list.filter { it.handed }.drop(RECENT).map { it.id }.toSet()
        val keep = list.filter { it.id !in old }
        _out.value = keep
        prefs.edit { putString(OUT, encode(keep)) }
    }

    private fun encode(list: List<NoteOut>): String =
        JSONArray(list.map { JSONObject().put("id", it.id).put("t", it.text).put("h", it.handed) }).toString()

    private fun decode(s: String?): List<NoteOut> = runCatching {
        val a = JSONArray(s ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map { NoteOut(it.getLong("id"), it.getString("t"), it.optBoolean("h")) }
    }.getOrDefault(emptyList())

    companion object {
        private const val KEY = "notes"
        private const val OUT = "out"
        private const val WIDGET = "keep_widget"
        const val MAX = 50_000
        const val RECENT = 10
    }
}
