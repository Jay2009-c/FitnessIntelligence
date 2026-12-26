package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.physiology.load.DailyLoadState

/** Scenario simulation accepts only user-specified future daily load values. */
class SimulationEngine(private val forecaster: LoadForecaster = LoadForecaster()) {
    fun simulate(
        currentDay: Long,
        observedDailyLoads: Map<Long, Double>,
        plannedDailyLoads: List<PlannedDailyLoad>,
    ): List<DailyLoadState> = forecaster.forecast(currentDay, observedDailyLoads, plannedDailyLoads)
}
