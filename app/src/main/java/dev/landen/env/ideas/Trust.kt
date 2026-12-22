package dev.landen.env.ideas

import android.content.Context

/**
 * M14: which chats and senders have earned auto-add, from your own Review answers only (never
 * from what a message says, and never from things added on their own). A source is trusted after
 * you've added 3 of its plans as they were, and stays trusted while your yeses outnumber your
 * "Not going"s and Undos 4 to 1. "Always ask for this chat" beats everything.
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
