package io.github.ladysharkyshark.obelus.gain

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.ladysharkyshark.obelus.ObelusApp

/**
 * Measures the whole library in the background. Android stops it after some minutes, and starts it
 * again later until everything is done.
 */
class LoudnessWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        (applicationContext as ObelusApp).loudnessMeter.measureAll()
        return Result.success()
    }

    companion object {
        /** To be called whenever songs may have been added or changed. */
        fun schedule(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<LoudnessWorker>()
                    .setConstraints(Constraints(requiresBatteryNotLow = true))
                    .build()
            // Replacing a running one makes it look at the library again. It only loses the album
            // that it was measuring.
            WorkManager.getInstance(context)
                .enqueueUniqueWork("loudness", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
