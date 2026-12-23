package io.github.ladysharkyshark.obelus.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.ladysharkyshark.obelus.obelus
import java.time.Duration

/**
 * Looks twice a day whether a backup is due, instead of only when one is. So one that fails, or a
 * phone that was off, only delays it by hours.
 */
class BackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        applicationContext.obelus.autoBackup.runIfDue()
        return Result.success()
    }

    companion object {
        const val NAME = "backup"

        /** Starts right away if it wasn't scheduled before. */
        fun schedule(context: Context, onlyCharging: Boolean) {
            val request =
                PeriodicWorkRequestBuilder<BackupWorker>(Duration.ofHours(12))
                    .setConstraints(
                        Constraints(requiresCharging = onlyCharging, requiresBatteryNotLow = true)
                    )
                    .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
