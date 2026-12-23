package dev.landen.env.notifications

import android.service.notification.StatusBarNotification
import dev.landen.env.notifications.model.Pipeline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * The notifications that are on the phone right now, in memory only. PendingIntents (open,
 * reply, action buttons) can't be saved, so after a process restart this is empty and reply is
 * disabled until the app posts again. Each entry remembers which Feed row it belongs to, so a
 * reused key from a different conversation never gets your reply.
 */
class LiveNotifications {
    data class Entry(
        val sbn: StatusBarNotification,
        val threadKey: String?,
        /** The redacted copy, without the code itself, for working out the Running row. */
        val prepared: Pipeline.Prepared? = null,
    )

    private val map = ConcurrentHashMap<String, Entry>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun put(sbn: StatusBarNotification, threadKey: String?, prepared: Pipeline.Prepared? = null) {
        val kept = prepared?.let { it.copy(code = null, codeRedactedBySystem = it.code != null || it.codeRedactedBySystem) }
        map[sbn.key] = Entry(sbn, threadKey, kept)
        _version.value++
    }

    fun remove(key: String) {
        if (map.remove(key) != null) _version.value++
    }

    fun clear() {
        map.clear()
        _version.value++
    }

    fun get(key: String?): Entry? = key?.let { map[it] }

    fun all(): Map<String, Entry> = map.toMap()

    /** Is any notification for this Feed row still in the panel? */
    fun hasThread(threadKey: String): Boolean = map.values.any { it.threadKey == threadKey }

    /** Every Feed row that still has a notification in the panel. */
    fun threads(): Set<String> = map.values.mapNotNull { it.threadKey }.toSet()

    /** The live notification for a Feed row, only if it still belongs to that row. */
    fun forRow(key: String?, threadKey: String): Entry? = get(key)?.takeIf { it.threadKey == threadKey }
}
