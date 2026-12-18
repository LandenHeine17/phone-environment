package dev.landen.env.notifications.model

/**
 * How notifications become Feed rows. A row is identified by its thread key.
 *
 * - Conversation ids (shortcut ids) always win. Package + title is only a fallback when an app
 *   gives no id, so two chats with different ids never merge.
 * - Apps reuse notification keys, so a reused key with a different conversation is a new row.
 */
enum class GroupMode {
    /** Chats: by conversation id, falling back to package + title. */
    Conversation,
    /** Email: one row per message (key + subject), so a reused key with a new subject is new. */
    PerItem,
    /** Everything else: by conversation id if any, else the notification key (updates replace). */
    ByKey,
    /** One shared row per app, like Instagram likes. */
    Batch,
}

object Grouping {
    fun threadKey(c: Captured, mode: GroupMode, title: String, batchName: String = "batch"): String {
        val pkg = c.packageName
        val conversation = c.shortcutId?.takeIf { it.isNotBlank() }
        return when (mode) {
            GroupMode.Conversation ->
                if (conversation != null) "$pkg|c:$conversation" else "$pkg|t:${title.trim().lowercase()}"
            GroupMode.PerItem -> "$pkg|e:${c.key}|${stableHash(title)}"
            GroupMode.ByKey -> if (conversation != null) "$pkg|c:$conversation" else "$pkg|k:${c.key}"
            GroupMode.Batch -> "$pkg|b:$batchName"
        }
    }

    /** Small stable hash (not String.hashCode's per-run guarantees, but stable enough and short). */
    fun stableHash(s: String): String {
        var h = 1125899906842597L
        for (ch in s) h = 31 * h + ch.code
        return java.lang.Long.toHexString(h)
    }
}
