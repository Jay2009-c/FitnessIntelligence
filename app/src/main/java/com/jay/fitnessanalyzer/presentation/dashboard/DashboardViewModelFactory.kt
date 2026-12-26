package com.jay.fitnessanalyzer.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanalyzer.data.repository.FitnessAnalysisRepository
import com.jay.fitnessanalyzer.domain.usecase.AnalyzeTrainingTrendsUseCase
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase

class DashboardViewModelFactory(
    private val repository: WorkoutRepositoryImpl,
    private val workoutDao: WorkoutDao,
    private val calculateUseCase: CalculateAdvancedMetricsUseCase,
    private val analyzeTrendsUseCase: AnalyzeTrainingTrendsUseCase,
    private val userPreferences: UserPreferences,
    private val analysisRepository: FitnessAnalysisRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return DashboardViewModel(repository, workoutDao, calculateUseCase, analyzeTrendsUseCase, userPreferences, analysisRepository) as T
    }
}
