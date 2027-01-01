package dev.landen.env.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A short list of things that went wrong, shown in Developer. Each entry is the area, the error's
 * class and the line of our code it came from. Never messages: an error message could quote
 * notification text, so it's never saved.
 */
class ProblemLog(context: Context) {
    private val prefs = context.getSharedPreferences("problem_log", Context.MODE_PRIVATE)

    data class Entry(val time: Long, val area: String, val what: String, /** 0 = before builds were noted. */ val build: Int = 0)

    private val _entries = MutableStateFlow(read())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    fun add(area: String, error: Throwable, sync: Boolean = false) = add(area, describe(error), sync)

    /** [what] must never hold notification text: package names, counts and class names only. */
    @Synchronized
    fun add(area: String, what: String, sync: Boolean = false) {
        val next = (listOf(Entry(System.currentTimeMillis(), area.take(40), what.take(200), dev.landen.env.BuildConfig.VERSION_CODE)) + read()).take(MAX)
        val arr = JSONArray()
        next.forEach { arr.put(JSONObject().put("t", it.time).put("a", it.area).put("w", it.what).put("b", it.build)) }
        prefs.edit(commit = sync) { putString("entries", arr.toString()) }
        _entries.value = next
    }

    @Synchronized
    fun clear() {
        prefs.edit { remove("entries") }
        _entries.value = emptyList()
    }

    private fun read(): List<Entry> = runCatching {
        val arr = JSONArray(prefs.getString("entries", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(o.getLong("t"), o.getString("a"), o.getString("w"), o.optInt("b"))
        }
    }.getOrDefault(emptyList())

    companion object {
        const val MAX = 40

        fun describe(error: Throwable): String {
            val root = generateSequence(error) { it.cause }.take(5).last()
            val frame = (root.stackTrace.firstOrNull { it.className.startsWith("dev.landen.env") } ?: root.stackTrace.firstOrNull())
                ?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }.orEmpty()
            val outer = if (root !== error) "${error.javaClass.simpleName} ← " else ""
            return outer + root.javaClass.simpleName + frame
        }
    }
}

/**
 * Safe mode: after 3 crashes in 2 minutes, the Feed, To-do, cards and modes pause so Home still
 * works. Written with commit() from the crash handler, before the process dies.
 */
class SafeModeStore(context: Context) {
    private val prefs = context.getSharedPreferences("safe_mode", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean("on", false))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    val isOn: Boolean get() = _on.value

    /** Called from the crash handler. Returns true if this crash turned safe mode on. */
    fun recordCrash(now: Long = System.currentTimeMillis()): Boolean {
        val recent = (prefs.getString("crashes", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() } + now)
            .filter { now - it <= WINDOW_MS }
            .takeLast(5)
        val trip = recent.size >= CRASHES
        prefs.edit(commit = true) {
            putString("crashes", recent.joinToString(","))
            if (trip) putBoolean("on", true)
        }
        if (trip) _on.value = true
        return trip
    }

    fun set(on: Boolean) {
        prefs.edit(commit = true) {
            putBoolean("on", on)
            if (!on) putString("crashes", "")
        }
        _on.value = on
    }

    companion object {
        const val CRASHES = 3
        const val WINDOW_MS = 2 * 60_000L

        /** Pure rule, for tests. */
        fun shouldTrip(crashTimes: List<Long>, now: Long): Boolean = crashTimes.count { now - it in 0..WINDOW_MS } >= CRASHES
    }
}

/** Switches for testing failure handling from Developer. */
class DevFlags(context: Context) {
    private val prefs = context.getSharedPreferences("dev_flags", Context.MODE_PRIVATE)
    private val _simulateDbFailure = MutableStateFlow(prefs.getBoolean("simulate_db_failure", false))
    val simulateDbFailureFlow: StateFlow<Boolean> = _simulateDbFailure.asStateFlow()

    var simulateDbFailure: Boolean
        get() = _simulateDbFailure.value
        set(v) {
            prefs.edit { putBoolean("simulate_db_failure", v) }
            _simulateDbFailure.value = v
        }
}
