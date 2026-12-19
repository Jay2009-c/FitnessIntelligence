package com.jay.fitnessanalyzer.presentation.dashboard

import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.domain.model.WorkoutSession

sealed interface DashboardState {
    object Loading : DashboardState
    data class Success(
        val sessions: List<WorkoutSession>,
        val trends: TrainingTrends? = null
    ) : DashboardState
    data class Error(val reason: String) : DashboardState
}
