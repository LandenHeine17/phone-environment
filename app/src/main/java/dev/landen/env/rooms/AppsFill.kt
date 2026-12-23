package dev.landen.env.rooms

import android.content.Context
import androidx.core.content.edit

/**
 * Remembers what Phone Env itself put in the Apps room, so it never touches a room you've arranged:
 * it fills an empty room once, and redoes that only while it's still exactly as filled (when you
 * then turn on usage access, your most-used apps move to the top).
 */
class AppsFill(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("apps_room", Context.MODE_PRIVATE)

    enum class Todo { Nothing, FirstFill, SortByUse }

    fun next(savedGrid: String, usageAllowed: Boolean): Todo = decide(savedGrid, prefs.getString(FILLED, null), prefs.getBoolean(BY_USE, false), usageAllowed)

    fun filled(grid: String, byUse: Boolean) = prefs.edit { putString(FILLED, grid).putBoolean(BY_USE, byUse) }

    var hideUsageTip: Boolean
        get() = prefs.getBoolean(NO_TIP, false)
        set(v) = prefs.edit { putBoolean(NO_TIP, v) }

    companion object {
        private const val FILLED = "filled"
        private const val BY_USE = "by_use"
        private const val NO_TIP = "no_usage_tip"

        /** Pure, tested. [filled] is null until the first fill. */
        fun decide(saved: String, filled: String?, byUse: Boolean, usageAllowed: Boolean): Todo = when {
            saved.isBlank() && filled == null -> Todo.FirstFill
            saved.isNotBlank() && saved == filled && usageAllowed && !byUse -> Todo.SortByUse
            else -> Todo.Nothing
        }
    }
}
