package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.physiology.load.LoadStateCalculator
import kotlin.math.sqrt

/** Compatibility projection over the canonical daily load state calculation. */
class TrainingLoadAnalyzer(
    @Suppress("UNUSED_PARAMETER") private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
) {
    fun calculateLoadMetrics(
        sessions: List<WorkoutSession>,
        fitness: FitnessMetrics,
        atTimestamp: Long = System.currentTimeMillis(),
    ): LoadMetrics {
        val eligible = sessions.filter { it.startTimeMillis <= atTimestamp }
        if (eligible.isEmpty()) return LoadMetrics(0f, 0f, 0f, 0f, 0f)
        val daily = eligible.groupBy { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }
            .mapValues { (_, daySessions) -> daySessions.sumOf { (it.banisterTrimp ?: it.trimpScore ?: 0f).toDouble() } }
        val state = LoadStateCalculator.calculate(daily).lastOrNull()
            ?: return LoadMetrics(0f, 0f, 0f, 0f, 0f)
        val today = TrainingDataUtils.toLocalEpochDay(atTimestamp)
        val recent = (0L..6L).map { (daily[today - it] ?: 0.0).coerceAtLeast(0.0) }
        val mean = recent.average()
        val sd = sqrt(recent.map { (it - mean) * (it - mean) }.average())
        val monotony = if (mean > 0.0 && sd > 0.0) (mean / sd).coerceAtMost(5.0) else 0.0
        val firstDay = daily.keys.minOrNull() ?: today
        val maturity = ((today - firstDay + 1L) / 21.0).coerceIn(0.0, 1.0)
        return LoadMetrics(
            acuteLoad = state.atl7.toFloat(),
            chronicLoad = state.ctl42.toFloat(),
            // Compatibility visualization only; never interpret this as injury risk.
            acwr = if (state.ctl28 > 0.0) (state.atl7 / state.ctl28 * maturity).toFloat() else 0f,
            monotony = monotony.toFloat(),
            strain = (recent.sum() * monotony).toFloat(),
        )
    }
}
