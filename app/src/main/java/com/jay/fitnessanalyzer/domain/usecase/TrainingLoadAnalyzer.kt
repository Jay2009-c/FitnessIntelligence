package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

class TrainingLoadAnalyzer(
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
) {

    fun calculateLoadMetrics(
        sessions: List<WorkoutSession>,
        fitness: FitnessMetrics,
        atTimestamp: Long = System.currentTimeMillis(),
    ): LoadMetrics {
        val validSessions = sessions.filter { it.startTimeMillis <= atTimestamp }
        if (validSessions.isEmpty()) {
            return LoadMetrics(0f, 0f, 0f, 0f, 0f, 0f)
        }

        // Prefer unified single-pass daily history when available so ACWR, monotony,
        // strain, and recovery debt stay mathematically consistent across every day.
        val dailySnapshot = fitnessEngine.calculateDailyHistory(validSessions, atTimestamp).lastOrNull()
        if (dailySnapshot != null) {
            return dailySnapshot.load.copy(
                acuteLoad = fitness.atl,
                chronicLoad = fitness.ctl42
            )
        }

        val today = TrainingDataUtils.toLocalEpochDay(atTimestamp)
        val dailyLoadsMap = validSessions.groupBy {
            TrainingDataUtils.toLocalEpochDay(it.startTimeMillis)
        }.mapValues { entry ->
            entry.value.sumOf { (it.trimpScore ?: 0f).toDouble() }
        }

        val lastSevenDaysLoads = (0..6).map { offset ->
            dailyLoadsMap[today - offset] ?: 0.0
        }

        val monotony = if (lastSevenDaysLoads.any { it > 0.0 }) {
            val mean = lastSevenDaysLoads.average()
            val stdDev = sqrt(lastSevenDaysLoads.asSequence().map { (it - mean) * (it - mean) }.average())
            val boundedStd = max(stdDev, max(mean * 0.15, 1.0))
            (mean / boundedStd).toFloat().coerceIn(0f, 5f)
        } else 0f

        val strain = lastSevenDaysLoads.sum().toFloat() * monotony
        val acwr = if (fitness.ctl28 > 0f) (fitness.atl / fitness.ctl28).coerceIn(0f, 5f) else 0f

        val firstDay = TrainingDataUtils.toLocalEpochDay(validSessions.minOf { it.startTimeMillis })
        val fitnessMultiplier = (fitness.ctl42 / 20f).coerceIn(0.5f, 2.5f)
        val recoveryCapacityPerDay = 40f * fitnessMultiplier
        var recoveryDebt = 0f
        for (day in firstDay..today) {
            val dayLoad = (dailyLoadsMap[day] ?: 0.0).toFloat().coerceIn(0f, 600f)
            recoveryDebt = max(0f, (recoveryDebt * exp(-0.15f)) - recoveryCapacityPerDay + dayLoad)
        }

        return LoadMetrics(
            acuteLoad = fitness.atl,
            chronicLoad = fitness.ctl42,
            acwr = acwr,
            monotony = monotony,
            strain = strain,
            recoveryDebt = recoveryDebt,
        )
    }
}
