package com.jay.fitnessanctuary.presentation.dashboard

import com.jay.fitnessanctuary.domain.model.TrainingTrends
import com.jay.fitnessanctuary.domain.model.WorkoutSession

sealed interface DashboardState {
    object Loading : DashboardState
    data class Success(
        val sessions: List<WorkoutSession>,
        val trends: TrainingTrends? = null
    ) : DashboardState
    data class Error(val reason: String) : DashboardState
}
