package dev.landen.env.ideas.model

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

/**
 * The imported model file (gemma3-1b-it-int4.litertlm, 584 MB). Copied into the app's private
 * storage, hashed with SHA-256 while it copies, and pinned: a file that later doesn't match its
 * size, date and hash is refused. Also keeps the battery numbers (runs and seconds per day).
 */
class ModelStore(private val context: Context) {

    sealed interface State {
        data object None : State
        data class Importing(val copiedMb: Long) : State
        data class Ready(val sha256: String, val sizeMb: Long) : State
        data class Problem(val why: String) : State
    }

    private val prefs = context.getSharedPreferences("model_store", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<State> = _state.asStateFlow()

    val file: File get() = File(File(context.filesDir, "models"), FILE_NAME)

    val isReady: Boolean get() = _state.value is State.Ready && file.exists()

    private fun readState(): State {
        val sha = prefs.getString("sha256", null) ?: return State.None
        val f = File(File(context.filesDir, "models"), FILE_NAME)
        if (!f.exists()) return State.None
        return State.Ready(sha, f.length() / MB)
    }

    /** Copies the picked file in. Refuses anything that isn't a model of about the right size. */
    suspend fun import(uri: Uri): State = withContext(Dispatchers.IO) {
        val target = file
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$FILE_NAME.part")
        val result = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (name != null && !name.endsWith(".litertlm", ignoreCase = true)) {
                return@runCatching State.Problem("That's $name. Pick the file that ends in .litertlm.")
            }
            resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        total += n
                        if (total > MAX_BYTES) return@runCatching State.Problem("That file is bigger than the 1B model should be. Pick gemma3-1b-it-int4.litertlm.")
                        if (total - lastReport > 16 * MB) {
                            lastReport = total
                            _state.value = State.Importing(total / MB)
                        }
                    }
                }
            } ?: return@runCatching State.Problem("Couldn't open that file.")
            if (total < MIN_BYTES) return@runCatching State.Problem("That file is too small to be the model (${total / MB} MB).")
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha != KNOWN_SHA256) {
                return@runCatching State.Problem(
                    if (total != KNOWN_SIZE) "That file is ${total / MB} MB, but Google's model is ${KNOWN_SIZE / MB} MB. The download may have stopped early; try it again."
                    else "That file doesn't match Google's published model, so it wasn't imported.",
                )
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) return@runCatching State.Problem("Couldn't save the model.")
            prefs.edit(commit = true) {
                putString("sha256", sha)
                putLong("size", target.length())
                putLong("modified", target.lastModified())
            }
            State.Ready(sha, target.length() / MB)
        }.getOrElse { State.Problem("Import failed (${it.javaClass.simpleName}).") }
        if (result !is State.Ready) runCatching { tmp.delete() }
        _state.value = if (result is State.Problem && readState() is State.Ready) result else result
        result
    }

    /**
     * Before each load: the file must still be the one you imported. Size and date are checked
     * every time; if either changed, the whole hash is checked again and a mismatch is refused.
     */
    fun verifiedPath(): String? {
        val f = file
        val sha = prefs.getString("sha256", null) ?: return null
        if (!f.exists()) return null
        if (f.length() == prefs.getLong("size", -1) && f.lastModified() == prefs.getLong("modified", -1)) return f.path
        val now = runCatching {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input -> val buf = ByteArray(1 shl 20); while (true) { val n = input.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
            d.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
        if (now != sha) {
            _state.value = State.Problem("The model file changed since you imported it, so it won't be used. Import it again.")
            return null
        }
        prefs.edit { putLong("size", f.length()); putLong("modified", f.lastModified()) }
        return f.path
    }

    fun delete() {
        runCatching { file.delete() }
        prefs.edit { remove("sha256"); remove("size"); remove("modified") }
        _state.value = State.None
    }

    // --- Battery numbers ---

    data class Usage(val runsToday: Int, val secondsToday: Double, val lastError: String?, val lastBatchAt: Long)

    fun usage(): Usage {
        val today = LocalDate.now().toString()
        val sameDay = prefs.getString("usage_day", null) == today
        return Usage(
            runsToday = if (sameDay) prefs.getInt("runs", 0) else 0,
            secondsToday = if (sameDay) prefs.getLong("ms", 0) / 1000.0 else 0.0,
            lastError = prefs.getString("last_error", null),
            lastBatchAt = prefs.getLong("last_batch", 0),
        )
    }

    fun record(runs: Int, ms: Long, error: String?) {
        val today = LocalDate.now().toString()
        val sameDay = prefs.getString("usage_day", null) == today
        prefs.edit {
            putString("usage_day", today)
            putInt("runs", (if (sameDay) prefs.getInt("runs", 0) else 0) + runs)
            putLong("ms", (if (sameDay) prefs.getLong("ms", 0) else 0) + ms)
            putString("last_error", error)
            putLong("last_batch", System.currentTimeMillis())
        }
    }

    companion object {
        const val FILE_NAME = "gemma3-1b-it-int4.litertlm"
        const val MB = 1024L * 1024L
        private const val MIN_BYTES = 300L * MB
        private const val MAX_BYTES = 1_200L * MB
        /** Runs per day at most (the plan's 80), 20 per batch. */
        const val DAILY_CAP = 80
        const val BATCH = 20

        /**
         * The SHA-256 Hugging Face publishes for litert-community/Gemma3-1B-IT's
         * gemma3-1b-it-int4.litertlm (584,417,280 bytes), read from its file listing on Dec 22, 2026.
         * Import refuses any other file. If Google ever re-uploads the model, this is the line to update.
         */
        const val KNOWN_SHA256: String = "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be"
        const val KNOWN_SIZE: Long = 584_417_280L
    }
}
