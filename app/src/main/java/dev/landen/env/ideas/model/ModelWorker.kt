package dev.landen.env.ideas.model

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.landen.env.EnvApp
import dev.landen.env.ideas.IdeasRepository
import java.util.concurrent.TimeUnit

/**
 * M13 batching. New ideas join one batch instead of starting their own, so the model is loaded once
 * for several messages:
 *  - something for today or tomorrow runs soon (expedited), unless the battery is low;
 *  - everything else waits up to 30 minutes, or runs right away while charging;
 *  - Battery Saver on or under 20%: hold until charging (Review shows the rules' guess meanwhile).
 * A card never waits for this longer than [IdeasRepository.AI_WAIT].
 */
class ModelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as EnvApp).container
        if (!c.modelStore.isReady || !c.settings.current.modelOn) {
            runCatching { c.ideas.showUnchecked() }
            return Result.success()
        }
        if (ModelQueue.holdForCharging(applicationContext)) {
            ModelQueue.scheduleWhenCharging(applicationContext)
            // Saving battery: don't keep cards from you until then.
            runCatching { c.ideas.showUnchecked() }
            return Result.success()
        }
        runCatching { c.modelRunner.runPending() }.onFailure { runCatching { c.ideas.showUnchecked() } }
        return Result.success()
    }
}

object ModelQueue {
    private const val NOW = "ideas-model-now"
    private const val LATER = "ideas-model-later"
    private const val CHARGING = "ideas-model-charging"

    /** [soon]: the plan is today or tomorrow. */
    fun schedule(context: Context, soon: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (holdForCharging(context)) {
            scheduleWhenCharging(context)
            return
        }
        if (soon || isCharging(context)) {
            wm.enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ModelWorker>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
            )
        } else {
            wm.enqueueUniqueWork(
                LATER,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ModelWorker>()
                    .setInitialDelay(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        }
    }

    fun scheduleWhenCharging(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            CHARGING,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ModelWorker>().setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build(),
        )
    }

    fun holdForCharging(context: Context): Boolean {
        if (isCharging(context)) return false
        val power = context.getSystemService(PowerManager::class.java)
        if (power?.isPowerSaveMode == true) return true
        val level = context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        return level in 0 until 20
    }

    fun isCharging(context: Context): Boolean {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }
}
