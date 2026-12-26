package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.model.WorkoutSession

/**
 * Compatibility adapter for the previous Room/UI contract. New analysis is produced by
 * [AnalyzeTrainingStateUseCase]; unsupported legacy scores are cleared instead of being
 * re-labelled as measured physiology. Source observations remain intact.
 */
class CalculateAdvancedMetricsUseCase(
    @Suppress("UNUSED_PARAMETER") pipeline: FitnessPredictionPipeline? = null,
    @Suppress("UNUSED_PARAMETER") intelligenceEngine: TrainingIntelligenceEngine? = null,
    @Suppress("UNUSED_PARAMETER") fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
) {
    companion object { const val ALGORITHM_VERSION = 4 }

    @Suppress("UNUSED_PARAMETER")
    constructor(ensemble: EnsembleInferenceEngine, intelligenceEngine: TrainingIntelligenceEngine,
                fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()) :
        this(LegacyEnsemblePipeline(ensemble), intelligenceEngine, fitnessEngine)

    private val analyzer = AnalyzeTrainingStateUseCase()

    fun execute(sessions: List<WorkoutSession>): List<WorkoutSession> {
        if (sessions.isEmpty()) return emptyList()
        val asOf = sessions.maxOf { it.endTimeMillis }
        val snapshot = analyzer.analyze(sessions, asOf)
        return sessions.sortedWith(compareBy<WorkoutSession> { it.startTimeMillis }.thenBy { it.sessionId }).map { session ->
            val estimates = snapshot.sessionEstimates[session.sessionId].orEmpty().associateBy { estimate ->
                when (estimate.methodId) {
                    "banister_interval_integrated_v1" -> "banister_trimp"
                    else -> estimate.methodId
                }
            }
            val trimp = estimates["banister_trimp"]?.value?.toFloat()
            session.copy(
                // Retain source observations. New derived values only occupy compatible fields.
                banisterTrimp = trimp,
                trimpScore = trimp,
                edwardsTrimp = null,
                luciaTrimp = null,
                estimatedVo2Max = null,
                cooperVo2Max = null,
                uthVo2Max = null,
                acsmVo2Max = null,
                friendVo2Max = null,
                tsbScore = null,
                strainScore = null,
                estimatedRecoveryHours = null,
                heartRateRecovery = null,
                readinessScore = null,
                estimatedRpe = null,
                aerobicEfficiency = null,
                efficiencyFactor = null,
                intensityFactor = null,
                mechanicalLoad = null,
                locomotionStress = null,
                mechanicalDensity = null,
                heartRateDriftPercent = null,
                heartRateDriftSeverity = null,
                aerobicLoad = null,
                anaerobicLoad = null,
                trainingEffectLabel = null,
                hrZoneDistribution = null,
                paceZoneDistribution = null,
                estimatedCarbsGrams = null,
                estimatedFatGrams = null,
                metabolicEfficiency = null,
                // This legacy scalar is not a metric-specific confidence estimate.
                confidenceScore = 0f,
            )
        }
    }
}
