package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.model.M4_RiskDay
import com.jay.fitnessanctuary.domain.model.WorkoutSession

/**
 * Prepares time-series windows of daily risk features for ML inference and simulations.
 */
@Deprecated("Legacy zero-padded M1-M6 sequence provider; retained for comparison only.")
class FeatureWindowProvider(
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
) {

    // Kept for source compatibility with callers passing EnsembleInferenceEngine or pipeline
    constructor(
        @Suppress("UNUSED_PARAMETER") ensemble: EnsembleInferenceEngine,
        @Suppress("UNUSED_PARAMETER") loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
        fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
    ) : this(fitnessEngine)

    fun prepareTemporalSequence(
        sessions: List<WorkoutSession>,
        windowSize: Int = 21
    ): List<M4_RiskDay> =
        PredictionMath.normalizeRiskSequence(prepareRawTemporalSequence(sessions, windowSize + 28))
            .takeLast(windowSize)

    /**
     * Produces daily raw features in O(N + D) for callers that need to append a
     * hypothetical day before rolling normalization.
     */
    fun prepareRawTemporalSequence(
        sessions: List<WorkoutSession>,
        windowSize: Int = 49
    ): List<M4_RiskDay> {
        val dailySnapshots = fitnessEngine.calculateDailyHistory(sessions)
        val window = dailySnapshots.takeLast(windowSize)

        return window.map { snap ->
            val ts = snap.dayStartMillis + (24L * 3600L * 1000L) - 1L
            M4_RiskDay(
                acwr = snap.load.acwr,
                monotony = snap.load.monotony,
                strain = snap.load.strain,
                ctlSlope = snap.fitness.ctlSlope,
                efficiencyDecay = fitnessEngine.calculateEfficiencyDecay(sessions, ts),
                autonomicInstability = fitnessEngine.calculateAutonomicInstability(sessions, ts),
                loadJump = fitnessEngine.calculateLoadJump(sessions, ts)
            )
        }
    }
}
