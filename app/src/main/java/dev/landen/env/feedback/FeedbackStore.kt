package dev.landen.env.feedback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Your feedback notes, in a small JSON file in the app's private storage. Not in the database on
 * purpose: it never needs a migration and survives a storage reset. Newest first.
 */
class FeedbackStore(context: Context, private val scope: CoroutineScope) {
    val pictures = FeedbackPictures(context)

    /** The note you're writing. Kept here so looking at another room for a moment doesn't lose it. */
    var draft by mutableStateOf("")
    var draftSpoken by mutableStateOf(false)
    var draftPictures by mutableStateOf(emptyList<String>())

    private val file = File(context.filesDir, "feedback.json")
    private val writeLock = Mutex()

    private val _entries = MutableStateFlow(read())
    val entries: StateFlow<List<FeedbackEntry>> = _entries.asStateFlow()

    fun add(text: String, spoken: Boolean, mode: String?, screen: String?, appVersion: String, pictures: List<String> = emptyList()): FeedbackEntry? {
        val clean = text.trim().take(FeedbackFormat.MAX_TEXT).ifEmpty { if (pictures.isEmpty()) "" else FeedbackFormat.ONLY_PICTURE }
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val id = maxOf(now, (_entries.value.maxOfOrNull { it.id } ?: 0L) + 1)
        val entry = FeedbackEntry(id, now, clean, spoken, mode, screen, appVersion, pictures = pictures)
        update { listOf(entry) + it }
        return entry
    }

    /** More pictures for a note that isn't sent yet. */
    fun addPictures(id: Long, names: List<String>) =
        update { list -> list.map { if (it.id == id) it.copy(pictures = (it.pictures + names).take(FeedbackFormat.MAX_PICTURES)) else it } }

    fun removePicture(id: Long, name: String) =
        update { list -> list.map { if (it.id == id) it.copy(pictures = it.pictures - name) else it } }

    fun delete(id: Long) = update { list -> list.filterNot { it.id == id } }

    fun clearAll() = update { emptyList() }

    /** Drops the notes that are already in a GitHub issue. */
    fun clearSent() = update { list -> list.filter { it.sentAt == null } }

    fun markSent(ids: Set<Long>, at: Long = System.currentTimeMillis()) =
        update { list -> list.map { if (it.id in ids) it.copy(sentAt = at) else it } }

    /** From a backup: adds notes you don't already have. */
    fun merge(incoming: List<FeedbackEntry>) = update { list ->
        val have = list.map { it.id }.toSet()
        (list + incoming.filter { it.id !in have }.map { e -> e.copy(pictures = e.pictures.filter { pictures.file(it).exists() }) }).sortedByDescending { it.time }
    }

    private fun update(block: (List<FeedbackEntry>) -> List<FeedbackEntry>) {
        synchronized(this) { _entries.value = block(_entries.value) }
        scope.launch(Dispatchers.IO) {
            writeLock.withLock {
                // Always write the newest list, so writes that finish out of order can't save an old one.
                val next = _entries.value
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(FeedbackFormat.encode(next))
                    if (!tmp.renameTo(file)) {
                        file.writeText(FeedbackFormat.encode(next))
                        tmp.delete()
                    }
                    pictures.tidy(next.flatMap { it.pictures }.toSet())
                }
            }
        }
    }

    private fun read(): List<FeedbackEntry> = runCatching {
        if (!file.exists()) emptyList() else FeedbackFormat.decode(file.readText()).sortedByDescending { it.time }
    }.getOrDefault(emptyList())
}
