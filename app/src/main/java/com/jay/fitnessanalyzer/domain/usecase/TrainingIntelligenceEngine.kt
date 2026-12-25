package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*
import kotlin.math.abs

/** Evidence summary adapter. It does not prescribe load or infer injury/readiness outcomes. */
class TrainingIntelligenceEngine {
    fun buildIntelligence(
        sessions: List<WorkoutSession>,
        loadMetrics: LoadMetrics,
        fitnessMetrics: FitnessMetrics,
        efficiencyTrend: List<EfficiencyPoint>,
        confidence: DataConfidence,
        mlRiskScore: Float = 0f,
        recoveryEndTimeMillis: Long? = null,
    ): TrainingIntelligence = TrainingIntelligence(
        currentState = TrainingState.MAINTAINING,
        stateDescription = "Reference load values summarize recorded sessions; this app has no validated injury or recovery outcome model.",
        readinessExplanation = "No validated readiness estimate is available.",
        trendInsights = emptyList(),
        anomalies = emptyList(),
        workoutClassifications = emptyMap(),
        mlRiskScore = 0f,
        recoveryEndTimeMillis = null,
        dailyLoadTarget = null,
        fuelEfficiencyScore = null,
        predictedReadinessImpact = emptyMap(),
        aiInterpretationVector = null,
    )

    /** Robust baselines use only direct, non-estimated observations at or before [asOfTimestamp]. */
    fun calculatePhysiologyProfile(
        sessions: List<WorkoutSession>,
        asOfTimestamp: Long = sessions.maxOfOrNull { it.startTimeMillis } ?: Long.MIN_VALUE,
    ): PhysiologyProfile {
        val eligible = sessions.filter { it.startTimeMillis <= asOfTimestamp }
        fun baseline(values: List<Float>): BaselineSnapshot {
            if (values.isEmpty()) return BaselineSnapshot()
            val sorted = values.filter { it.isFinite() }.sorted()
            if (sorted.isEmpty()) return BaselineSnapshot()
            val median = median(sorted)
            val mad = median(sorted.map { abs(it - median) }.sorted()) * 1.4826f
            return BaselineSnapshot(mediumTerm28d = median, standardDeviation = mad)
        }
        val rhr = eligible.filter { !it.isRestingHrEstimated }.mapNotNull { it.restingHeartRate?.toFloat() }
        val hrv = eligible.filter { !it.isHrvEstimated }.mapNotNull { it.hrvRmssd?.takeIf { value -> value.isFinite() && value > 0f } }
        val sleep = eligible.mapNotNull { it.sleepHours?.takeIf { value -> value.isFinite() && value in 0f..24f } }
        val avgHr = eligible.mapNotNull { it.averageHeartRate?.takeIf { value -> value.isFinite() && value in 25f..240f } }
        val efficiency = eligible.mapNotNull { it.aerobicEfficiency?.takeIf { value -> value.isFinite() && value > 0f } }
        val load = eligible.mapNotNull { it.banisterTrimp ?: it.trimpScore }
        return PhysiologyProfile(
            rollingRestingHr = baseline(rhr),
            avgTrainingHr = baseline(avgHr),
            avgEfficiency = baseline(efficiency),
            typicalWeeklyLoad = baseline(load),
            hrvBaseline = baseline(hrv),
            sleepQualityBaseline = baseline(sleep),
        )
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return Float.NaN
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2f
    }
}
