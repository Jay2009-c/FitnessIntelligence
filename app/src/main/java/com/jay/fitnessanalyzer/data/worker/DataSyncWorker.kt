package com.jay.fitnessanalyzer.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jay.fitnessanalyzer.data.local.FitnessDatabase
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase
import com.jay.fitnessanalyzer.domain.usecase.EnsembleInferenceEngine
import com.jay.fitnessanalyzer.domain.usecase.FitnessPredictionPipeline
import com.jay.fitnessanalyzer.domain.usecase.LegacyEnsemblePipeline
import com.jay.fitnessanalyzer.domain.usecase.TrainingIntelligenceEngine

class DataSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val pipeline: FitnessPredictionPipeline =
            LegacyEnsemblePipeline(EnsembleInferenceEngine(applicationContext))
        return try {
            val database = FitnessDatabase.getDatabase(applicationContext)
            val userPreferences = UserPreferences(applicationContext)

            val intelligenceEngine = TrainingIntelligenceEngine()
            val calculateUseCase = CalculateAdvancedMetricsUseCase(pipeline, intelligenceEngine)
            val repository = WorkoutRepositoryImpl(
                applicationContext,
                database.workoutDao(),
                userPreferences,
                calculateUseCase
            )

            if (userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)) {
                repository.reprocessAndSaveAllWorkouts(force = true)
            }
            repository.runLocalHealthConnectSync()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        } finally {
            pipeline.close()
        }
    }
}
