package com.jay.fitnessanctuary.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jay.fitnessanctuary.data.runtime.FitnessRuntimeFactory

class DataSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val active = FitnessRuntimeFactory.create(applicationContext)
            val userPreferences = active.userPreferences

            if (active.repository.isReprocessRequired()) {
                active.repository.reprocessAndSaveAllWorkouts(force = true)
            }
            active.repository.runLocalHealthConnectSync()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
