package com.jay.fitnessanalyzer.domain.usecase

/** Compatibility shell. M1-M6 are disabled and cannot emit production metrics. */
@Deprecated("Legacy M1-M6 inference is disabled. Use metric-specific validated model contracts.")
class LegacyEnsemblePipeline(
    private val ensemble: EnsembleInferenceEngine,
) : FitnessPredictionPipeline {
    override fun predictSession(input: SessionPredictionInput): SessionPredictionResult =
        error("Legacy M1-M6 inference is disabled")

    override fun predictTrends(input: TrendPredictionInput): TrendPredictionResult =
        error("Legacy M1-M6 inference is disabled")

    override fun predictRiskFromSequence(rawSequence: List<com.jay.fitnessanalyzer.domain.model.M4_RiskDay>): Float =
        error("Legacy risk inference is disabled")

    override fun close() = ensemble.close()
}
