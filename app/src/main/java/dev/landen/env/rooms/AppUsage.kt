package dev.landen.env.rooms

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import dev.landen.env.core.AppContainer
import dev.landen.env.settings.startSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Which apps you use most, from Android's own screen time numbers. Only with "Usage access", which
 * you turn on in Android's settings. The numbers are read when the Apps room is filled and thrown
 * away again: only the finished layout is saved, and nothing leaves the phone.
 */
object AppUsage {
    private const val DAYS = 30L

    fun allowed(context: Context): Boolean = runCatching {
        context.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun ask(context: Context) = context.startSafely(
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}")),
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
    )

    private fun minutes(context: Context): Map<String, Long> {
        if (!allowed(context)) return emptyMap()
        val now = System.currentTimeMillis()
        return runCatching {
            context.getSystemService(UsageStatsManager::class.java)
                .queryAndAggregateUsageStats(now - DAYS * 24 * 60 * 60_000L, now)
                .mapValues { it.value.totalTimeInForeground }
        }.getOrDefault(emptyMap())
    }

    /** Your apps with what [AppsLayout] needs. Leaves out work and Private Space apps, and Phone Env itself. */
    suspend fun facts(context: Context, c: AppContainer): List<AppFacts> = withContext(Dispatchers.IO) {
        val used = minutes(context)
        val pins = runCatching { c.pins.pinned.first() }.getOrDefault(emptyList()).toSet()
        val pm = context.packageManager
        c.apps.apps.value
            .filter { !it.isPrivate && !it.isWorkProfile && it.packageName != context.packageName }
            .map { a ->
                AppFacts(
                    key = a.key,
                    label = a.label,
                    packageName = a.packageName,
                    category = runCatching { pm.getApplicationInfo(a.packageName, 0).category }.getOrDefault(android.content.pm.ApplicationInfo.CATEGORY_UNDEFINED),
                    usedMs = used[a.packageName] ?: 0,
                    pinned = a.key in pins,
                )
            }
    }
}
