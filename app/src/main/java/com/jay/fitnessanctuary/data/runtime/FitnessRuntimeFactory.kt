package com.jay.fitnessanctuary.data.runtime

import android.content.Context
import com.jay.fitnessanctuary.data.local.FitnessDatabase
import com.jay.fitnessanctuary.data.local.UserPreferences
import com.jay.fitnessanctuary.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanctuary.data.repository.FitnessAnalysisRepository
import com.jay.fitnessanctuary.domain.usecase.*

data class FitnessRuntime(
    val database: FitnessDatabase,
    val userPreferences: UserPreferences,
    val calculateUseCase: CalculateAdvancedMetricsUseCase,
    val analyzeTrendsUseCase: AnalyzeTrainingTrendsUseCase,
    val analyzeTrainingStateUseCase: AnalyzeTrainingStateUseCase,
    val analysisRepository: FitnessAnalysisRepository,
    val repository: WorkoutRepositoryImpl,
)

/** One construction path shared by the foreground app and background worker. */
object FitnessRuntimeFactory {
    fun create(context: Context): FitnessRuntime {
        val appContext = context.applicationContext
        val database = FitnessDatabase.getDatabase(appContext)
        val userPreferences = UserPreferences(appContext)
        val intelligence = TrainingIntelligenceEngine()
        val calculate = CalculateAdvancedMetricsUseCase(intelligenceEngine = intelligence)
        val analyzeState = AnalyzeTrainingStateUseCase()
        val analysisRepository = FitnessAnalysisRepository(database.fitnessAnalysisDao())
        val repository = WorkoutRepositoryImpl(appContext, database.workoutDao(), userPreferences, calculate,
            database.fitnessAnalysisDao(), analysisRepository, analyzeState)
        return FitnessRuntime(database, userPreferences, calculate,
            AnalyzeTrainingTrendsUseCase(intelligenceEngine = intelligence),
            analyzeState, analysisRepository, repository)
    }
}
