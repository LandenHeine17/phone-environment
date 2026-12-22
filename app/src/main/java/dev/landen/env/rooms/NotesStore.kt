package dev.landen.env.rooms

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Notes room's scratchpad: one page of text, kept on the phone (and in backups). */
class NotesStore(context: Context) {
    private val prefs = context.getSharedPreferences("env_notes", Context.MODE_PRIVATE)
    private val _text = MutableStateFlow(prefs.getString(KEY, "").orEmpty())
    val text: StateFlow<String> = _text.asStateFlow()

    fun set(value: String) {
        val v = value.take(MAX)
        _text.value = v
        prefs.edit { putString(KEY, v) }
    }

    /** From a backup: your notes are added under what's already here, never replaced. */
    fun merge(restored: String) {
        val r = restored.trim()
        if (r.isEmpty() || _text.value.contains(r)) return
        set(if (_text.value.isBlank()) r else _text.value.trimEnd() + "\n\n" + r)
    }

    companion object {
        private const val KEY = "notes"
        const val MAX = 50_000
    }
}
