package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.physiology.load.DailyLoadState
import com.jay.fitnessanctuary.domain.physiology.load.LoadStateCalculator

data class PlannedDailyLoad(val epochDay: Long, val plannedLoad: Double, val unit: String = "Banister_TRIMP")

/** Projects load state only from an explicitly supplied schedule. */
class LoadForecaster {
    fun forecast(currentDay: Long, currentDailyLoads: Map<Long, Double>, planned: List<PlannedDailyLoad>): List<DailyLoadState> {
        val valid = planned.filter { it.epochDay > currentDay && it.plannedLoad.isFinite() && it.plannedLoad >= 0.0 && it.unit == "Banister_TRIMP" }
        if (valid.isEmpty()) return emptyList()
        val combined = currentDailyLoads.toMutableMap()
        valid.forEach { combined[it.epochDay] = (combined[it.epochDay] ?: 0.0) + it.plannedLoad }
        return LoadStateCalculator.calculate(combined).filter { it.day > currentDay }
    }
}
