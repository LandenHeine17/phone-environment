package dev.landen.env.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteFullException
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.core.DevFlags
import dev.landen.env.core.ProblemLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DbUnavailable(why: String) : Exception(why)

/**
 * Opens the database the first time something needs it, always off the main thread, and checks
 * it really opened (which runs migrations). If it can't open:
 *  - disk full / locked: try again next time, keep the data;
 *  - anything else (corrupt file, failed migration): delete it, start fresh, and tell you on Home.
 * Home never touches this, so Home opens either way.
 */
class DbHolder(
    private val context: Context,
    private val problems: ProblemLog,
    private val flags: DevFlags,
) {
    private val mutex = Mutex()
    @Volatile private var instance: EnvDatabase? = null
    private val prefs = context.getSharedPreferences("db_status", Context.MODE_PRIVATE)

    private val _wasReset = MutableStateFlow(prefs.getBoolean("was_reset", false))
    /** True after a reset, until you tap the banner. */
    val wasReset: StateFlow<Boolean> = _wasReset.asStateFlow()

    private val _unavailable = MutableStateFlow(false)
    /** True while the last open failed (or the Developer test switch is on). */
    val unavailable: StateFlow<Boolean> = _unavailable.asStateFlow()

    suspend fun get(): EnvDatabase {
        if (flags.simulateDbFailure) {
            _unavailable.value = true
            throw DbUnavailable("test switch in Developer")
        }
        instance?.let { return it }
        return mutex.withLock { withContext(Dispatchers.IO) { instance ?: open() } }
    }

    private fun tryOpen(): Result<EnvDatabase> {
        val db = EnvDatabase.build(context)
        return runCatching {
            db.openHelper.writableDatabase // opens + migrates + validates
            db
        }.onFailure { runCatching { db.close() } }
    }

    private fun open(): EnvDatabase {
        // Android quietly replaces a file that isn't a database at all; catch that first so Home can say so.
        val file = context.getDatabasePath(EnvDatabase.NAME)
        if (notADatabase(file)) {
            problems.add("database", "file wasn't a database")
            Log.w(TAG, "not a database file, resetting")
            runCatching { context.deleteDatabase(EnvDatabase.NAME) }
            markReset()
        }
        val first = tryOpen()
        first.getOrNull()?.let { return ready(it) }
        val error = first.exceptionOrNull()!!
        problems.add("database", error)
        Log.w(TAG, "open failed: ${error.javaClass.simpleName}")

        if (error is SQLiteFullException || error is SQLiteDatabaseLockedException) {
            _unavailable.value = true
            throw DbUnavailable("storage full or busy")
        }

        // Corrupt or a migration failed: start fresh rather than crash on every launch.
        runCatching { context.deleteDatabase(EnvDatabase.NAME) }
        markReset()
        val second = tryOpen()
        second.getOrNull()?.let { return ready(it) }
        problems.add("database (after reset)", second.exceptionOrNull()!!)
        _unavailable.value = true
        throw DbUnavailable("couldn't open even after a reset")
    }

    private fun ready(db: EnvDatabase): EnvDatabase {
        instance = db
        _unavailable.value = false
        return db
    }

    private fun markReset() {
        prefs.edit(commit = true) { putBoolean("was_reset", true) }
        _wasReset.value = true
    }

    /** True for a non-empty file whose first bytes aren't SQLite's header. */
    private fun notADatabase(file: java.io.File): Boolean = runCatching {
        if (!file.exists() || file.length() == 0L) return false
        val header = ByteArray(16)
        val read = file.inputStream().use { it.read(header) }
        read < 16 || !header.copyOf(15).contentEquals("SQLite format 3".toByteArray())
    }.getOrDefault(false)

    fun acknowledgeReset() {
        prefs.edit { putBoolean("was_reset", false) }
        _wasReset.value = false
    }

    /** Called when the Developer test switch goes off. */
    fun clearUnavailable() {
        if (!flags.simulateDbFailure) _unavailable.value = false
    }

    private companion object {
        const val TAG = "EnvDb"
    }
}
