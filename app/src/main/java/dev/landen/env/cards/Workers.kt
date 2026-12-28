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

/** Keeps your Immich album in step. Away from home it may not be reachable: then the next time will do. */
class ImmichWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as EnvApp).container
        if (container.immich.state.value.albumId != null) container.immich.sync(maxAgeMs = 60 * 60_000L)
        return Result.success()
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
        wm.enqueueUniquePeriodicWork(
            "immich",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ImmichWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }
}
