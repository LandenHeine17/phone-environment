package dev.landen.env.ideas

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which chats and senders have earned auto-add, from your own Review answers only (never
 * from what a message says, and never from things added on their own). A source is trusted after
 * you've added 3 of its plans as they were, and stays trusted while your yeses outnumber your
 * Noes and Undos 4 to 1. "Always ask for this chat" beats everything.
 */
object TrustRule {
    const val MIN_YES = 3

    fun isTrusted(yes: Int, no: Int): Boolean = yes >= MIN_YES && yes >= 4 * no

    /** What one answer counts as. Null = it says nothing about trust. */
    fun count(status: String): Boolean? = when (status) {
        IdeaStatus.ADDED, IdeaStatus.TASK -> true
        IdeaStatus.NOT_GOING -> false
        else -> null
    }
}

class TrustStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("env_idea_trust", Context.MODE_PRIVATE)

    fun record(sourceKey: String, yes: Boolean) {
        val k = (if (yes) "y:" else "n:") + sourceKey
        prefs.edit().putInt(k, prefs.getInt(k, 0) + 1).apply()
    }

    fun isTrusted(sourceKey: String): Boolean = TrustRule.isTrusted(prefs.getInt("y:$sourceKey", 0), prefs.getInt("n:$sourceKey", 0))

    fun clear() = prefs.edit().clear().apply()
}

/** Where learning is kept, so [IdeasRepository] can be tested without a phone. */
interface TasteBook {
    val tastes: List<Taste>
    val tally: Map<String, Tally>
    /** [placeName]: what to call the chat in What I've learned. */
    fun count(key: String, yes: Int, no: Int, placeName: String)
    fun save(t: Taste)
    fun forget(id: String)
}

/** What Review learned: how often you said yes and no, and what you explained. Counts and your own words, no messages. */
class TasteStore(context: Context) : TasteBook {
    private val prefs = context.applicationContext.getSharedPreferences("env_tastes", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(readTastes())
    val all: StateFlow<List<Taste>> = _all.asStateFlow()
    private val _counts = MutableStateFlow(readTally())
    val counts: StateFlow<Map<String, Tally>> = _counts.asStateFlow()

    override val tastes: List<Taste> get() = _all.value
    override val tally: Map<String, Tally> get() = _counts.value

    @Synchronized
    override fun count(key: String, yes: Int, no: Int, placeName: String) {
        prefs.edit().putString("name:" + key.substringBefore('\t'), placeName).apply()
        val t = tally[key] ?: Tally()
        val next = Tally((t.yes + yes).coerceAtLeast(0), (t.no + no).coerceAtLeast(0))
        write(if (next == Tally()) tally - key else tally + (key to next))
    }

    fun placeName(key: String): String = key.substringBefore('\t').let { p -> prefs.getString("name:$p", null) ?: p.substringAfterLast('|') }

    /** Forget that you said no to this. Returns what it was, for Undo. */
    @Synchronized
    fun forgetCount(key: String): Tally? = tally[key].also { write(tally - key) }

    @Synchronized
    fun putBack(key: String, t: Tally) = write(tally + (key to t))

    @Synchronized
    override fun save(t: Taste) = write(listOf(t) + tastes.filterNot { it.id == t.id })

    @Synchronized
    override fun forget(id: String) = write(tastes.filterNot { it.id == id })

    @Synchronized
    fun restore(more: List<Taste>): Int {
        val have = tastes.map { it.id }.toSet()
        val new = more.filterNot { it.id in have }
        write((tastes + new).sortedByDescending { it.at })
        return new.size
    }

    private fun write(t: List<Taste>) {
        val kept = t.take(MAX)
        prefs.edit().putString("tastes", JSONArray().apply { kept.forEach { put(it.toJson()) } }.toString()).apply()
        _all.value = kept
    }

    private fun write(t: Map<String, Tally>) {
        prefs.edit().putString("tally", JSONObject().apply { t.forEach { (k, v) -> put(k, "${v.yes},${v.no}") } }.toString()).apply()
        _counts.value = t
    }

    private fun readTastes(): List<Taste> = runCatching {
        JSONArray(prefs.getString("tastes", "[]")).let { a -> (0 until a.length()).mapNotNull { Taste.fromJson(a.getJSONObject(it)) } }
    }.getOrDefault(emptyList())

    private fun readTally(): Map<String, Tally> = runCatching {
        val o = JSONObject(prefs.getString("tally", "{}")!!)
        o.keys().asSequence().associateWith { k -> o.getString(k).split(',').let { Tally(it[0].toInt(), it[1].toInt()) } }
    }.getOrDefault(emptyMap())

    private companion object { const val MAX = 100 }
}
