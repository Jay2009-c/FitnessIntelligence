package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.PlannedWorkout

/**
 * Time-series forecaster for future Acute:Chronic Workload Ratio (ACWR).
 * Uses the same 1/tau EMA constants (1/7 acute, 1/28 chronic) as [FitnessTrendEngine].
 */
class LoadForecaster {

    /**
     * Predicts the Acute:Chronic Workload Ratio (ACWR) for a planned workout schedule.
     */
    fun predict(upcomingSchedule: List<PlannedWorkout>, currentLoad: LoadMetrics): Float {
        var simulatedAcuteLoad = currentLoad.acuteLoad.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        var simulatedChronicLoad = currentLoad.chronicLoad.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f

        val alphaAcute = 1.0f / 7.0f
        val alphaChronic = 1.0f / 28.0f

        val workoutsByDay = upcomingSchedule
            .filter { it.dayOffset >= 0 && it.plannedDurationMinutes > 0 && it.expectedIntensity.isFinite() }
            .groupBy { it.dayOffset }

        val horizon = upcomingSchedule
            .filter { it.dayOffset >= 0 }
            .maxOfOrNull { it.dayOffset } ?: 0
        for (day in 0..horizon) {
            val estimatedTrimp = workoutsByDay[day].orEmpty().sumOf { workout ->
                (workout.plannedDurationMinutes.coerceIn(0, 480) *
                    workout.expectedIntensity.coerceIn(0f, 1.5f) * 1.5f).toDouble()
            }.toFloat().coerceAtMost(600f)
            simulatedAcuteLoad += (estimatedTrimp - simulatedAcuteLoad) * alphaAcute
            simulatedChronicLoad += (estimatedTrimp - simulatedChronicLoad) * alphaChronic
        }

        return if (simulatedChronicLoad > 1f) {
            (simulatedAcuteLoad / simulatedChronicLoad).coerceIn(0f, 5f)
        } else 1.0f
    }

    /**
     * Combines an explicit planned schedule (if provided) with the ML 3-day TRIMP forecast
     * so longitudinal risk forecasting reflects predicted upcoming training load.
     */
    fun predictWithModelForecast(
        mlForecastTrimp: FloatArray,
        currentLoad: LoadMetrics,
        upcomingSchedule: List<PlannedWorkout> = emptyList()
    ): Float {
        if (upcomingSchedule.isNotEmpty()) {
            return predict(upcomingSchedule, currentLoad)
        }

        var simulatedAcuteLoad = currentLoad.acuteLoad.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        var simulatedChronicLoad = currentLoad.chronicLoad.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        if (mlForecastTrimp.isEmpty() || simulatedChronicLoad <= 1f) {
            return currentLoad.acwr
        }

        val alphaAcute = 1.0f / 7.0f
        val alphaChronic = 1.0f / 28.0f
        // Bound ML forecast relative to current chronic load so frozen model artifacts
        // cannot invent unrealistic 600-TRIMP consecutive days for light exercisers.
        val plausibleCap = (simulatedChronicLoad * 3.5f).coerceIn(80f, 450f)

        mlForecastTrimp.take(3).forEach { rawForecast ->
            val dayLoad = rawForecast.takeIf { it.isFinite() }?.coerceIn(0f, plausibleCap) ?: 0f
            simulatedAcuteLoad += (dayLoad - simulatedAcuteLoad) * alphaAcute
            simulatedChronicLoad += (dayLoad - simulatedChronicLoad) * alphaChronic
        }

        return (simulatedAcuteLoad / simulatedChronicLoad).coerceIn(0f, 5f)
    }
}
