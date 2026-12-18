package dev.landen.env.notifications

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How often each learned rule caught something, for "What I've learned". A small prefs file,
 * written as notifications come in. Counts only, never text.
 */
class LearnedStats(context: Context) {
    data class Hit(val count: Int, val lastAt: Long)

    private val prefs = context.getSharedPreferences("learned_hits", Context.MODE_PRIVATE)
    private val _hits = MutableStateFlow(read())
    val hits: StateFlow<Map<String, Hit>> = _hits.asStateFlow()

    private fun read(): Map<String, Hit> = prefs.all.mapNotNull { (k, v) ->
        val parts = (v as? String)?.split(',') ?: return@mapNotNull null
        val count = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
        k to Hit(count, parts.getOrNull(1)?.toLongOrNull() ?: 0L)
    }.toMap()

    fun record(ruleId: String, now: Long = System.currentTimeMillis()) {
        synchronized(this) {
            val next = Hit((_hits.value[ruleId]?.count ?: 0) + 1, now)
            prefs.edit { putString(ruleId, "${next.count},${next.lastAt}") }
            _hits.value = _hits.value + (ruleId to next)
        }
    }

    fun forget(ruleId: String) {
        synchronized(this) {
            prefs.edit { remove(ruleId) }
            _hits.value = _hits.value - ruleId
        }
    }
}
