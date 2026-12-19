package dev.landen.env.notifications.model

/**
 * "Take over the shade": when is it OK to clear an app's original notification?
 * Off by default, allowlisted apps only, and never for anything that matters right now.
 */
object TakeoverPolicy {

    private val neverCategories = setOf(
        Categories.CALL, Categories.MISSED_CALL, Categories.ALARM, Categories.REMINDER, Categories.EVENT,
        Categories.NAVIGATION, Categories.TRANSPORT, Categories.STOPWATCH, Categories.SYSTEM, "err", "status",
    )

    private val neverPackagePrefixes = listOf("android", "com.android.", "com.samsung.", "com.sec.", "com.google.android.dialer", "com.google.android.deskclock")

    private val emergencyPackages = setOf(
        "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver",
        "com.samsung.android.cellbroadcastreceiver",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
    )

    data class Context(
        val enabled: Boolean,
        val allowlist: Set<String>,
        val lockPartyPackage: String?,
        val selfPackage: String,
        /** "Hide everything from Samsung's panel": every app counts as picked. Never-list still applies. */
        val allApps: Boolean = false,
    )

    /** Why an app can never be allowlisted (null = it can). */
    fun blockedReason(pkg: String, lockPartyPackage: String?, selfPackage: String): String? = when {
        pkg == lockPartyPackage -> "Lock Party is never touched"
        pkg == selfPackage || pkg.startsWith("dev.landen.env") -> "This app"
        pkg in emergencyPackages -> "Emergency alerts"
        neverPackagePrefixes.any { pkg == it || pkg.startsWith(it) } -> "System and Samsung apps"
        else -> null
    }

    fun canDismiss(c: Captured, hadCode: Boolean, ctx: Context): Boolean {
        if (!ctx.enabled) return false
        if (!ctx.allApps && c.packageName !in ctx.allowlist) return false
        if (blockedReason(c.packageName, ctx.lockPartyPackage, ctx.selfPackage) != null) return false
        if (c.category in neverCategories) return false
        if (c.hasFullScreenIntent || c.isOngoing) return false
        if (hadCode) return false // codes are never hidden
        return true
    }
}
