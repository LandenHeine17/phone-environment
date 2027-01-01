package dev.landen.env.cards

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.landen.env.EnvApp
import java.util.concurrent.TimeUnit

/** Hourly weather refresh (only when online). */
class WeatherWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as EnvApp).container.weather
        if (!repo.isConfigured()) return Result.success()
        return if (repo.refresh(maxAgeMs = 45 * 60_000L)) Result.success() else Result.retry()
    }
}

/** Daily cleanup: Raw log kept 7 days, Feed 30 days. */
class CleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as EnvApp).container
        return runCatching { container.feedRepository.cleanup() }.fold({ Result.success() }, { Result.retry() })
    }
}

object Schedules {
    fun ensure(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            "weather",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeatherWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS).build(),
        )
        // Builds 139 to 222 read your Immich album every 6 hours. Now only Sync now does, and Android would
        // keep the old schedule through an update, so it's taken off by name.
        wm.cancelUniqueWork("immich")
    }
}
