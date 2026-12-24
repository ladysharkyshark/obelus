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
import kotlinx.serialization.SerializationException

/** Looks up how popular songs are in the background, once there is a connection. */
class PopularityWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        try {
            applicationContext.obelus.popularityFinder.update()
            Result.success()
        } catch (e: IOException) {
            Log.w("PopularityWorker", "Trying again later: $e")
            // WorkManager waits longer each time, from 30 seconds to 5 hours.
            Result.retry()
        } catch (e: RefusedException) {
            giveUp(e)
        } catch (e: SerializationException) {
            giveUp(e)
        }

    /** Until the next scan. */
    private fun giveUp(e: Exception): Result {
        Log.w("PopularityWorker", "Giving up: $e")
        return Result.failure()
    }

    companion object {
        /** To be called whenever there may be something to look up. Often there is nothing. */
        fun schedule(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<PopularityWorker>()
                    .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                    .build()
            // Replacing a running one makes it look at the library again. It only loses what it
            // was just asking for.
            WorkManager.getInstance(context)
                .enqueueUniqueWork("popularity", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
