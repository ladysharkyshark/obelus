package io.github.ladysharkyshark.obelus.listenbrainz

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.obelus
import java.io.IOException

/** Sends plays and favorites to ListenBrainz, once there is a connection. */
class ListenWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        try {
            applicationContext.obelus.listenSender.send()
            Result.success()
        } catch (e: IOException) {
            Log.w("ListenWorker", "Trying again later: $e")
            // WorkManager waits longer each time, from 30 seconds to 5 hours.
            Result.retry()
        } catch (e: RefusedException) {
            // Until there is something new to send, or the app starts again.
            Log.w("ListenWorker", "Giving up: $e")
            Result.failure()
        }

    companion object {
        fun schedule(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<ListenWorker>()
                    .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                    .build()
            // One that waits to try again shouldn't make new plays wait as well. One that is running
            // only loses what it was just sending, and ListenBrainz ignores what it gets twice.
            WorkManager.getInstance(context)
                .enqueueUniqueWork("listens", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
