package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*

/** Compatibility projection for the current dashboard, backed by descriptive load views only. */
class AnalyzeTrainingTrendsUseCase(
    @Suppress("UNUSED_PARAMETER") private val pipeline: FitnessPredictionPipeline? = null,
    @Suppress("UNUSED_PARAMETER") private val loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
    private val insightGenerator: InsightGenerator = InsightGenerator(),
    @Suppress("UNUSED_PARAMETER") private val intelligenceEngine: TrainingIntelligenceEngine = TrainingIntelligenceEngine(),
    @Suppress("UNUSED_PARAMETER") private val simulationEngine: SimulationEngine = SimulationEngine(),
    @Suppress("UNUSED_PARAMETER") private val loadForecaster: LoadForecaster = LoadForecaster(),
) {
    constructor(
        ensemble: EnsembleInferenceEngine,
        loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
        fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
        insightGenerator: InsightGenerator = InsightGenerator(),
        intelligenceEngine: TrainingIntelligenceEngine = TrainingIntelligenceEngine(),
        simulationEngine: SimulationEngine = SimulationEngine(),
        loadForecaster: LoadForecaster = LoadForecaster(),
    ) : this(LegacyEnsemblePipeline(ensemble), loadAnalyzer, fitnessEngine, insightGenerator,
        intelligenceEngine, simulationEngine, loadForecaster)

    fun execute(sessions: List<WorkoutSession>): TrainingTrends {
        val actual = sessions.filter { TrainingDataUtils.isActualWorkout(it) }.sortedBy { it.startTimeMillis }
        if (actual.isEmpty()) {
            val emptyLoad = LoadMetrics(0f, 0f, 0f, 0f, 0f)
            val emptyFitness = FitnessMetrics(0f, 0f, 0f, 0f)
            return TrainingTrends(null, null, emptyLoad, emptyFitness,
                listOf(TrainingInsight("Insufficient data", "Sync an eligible workout to establish load history.", InsightType.INFO, 5)),
                emptyList(), DataConfidence.LOW, PhysiologyProfile(),
                TrainingIntelligence(currentState = TrainingState.MAINTAINING,
                    stateDescription = "Insufficient workout history for training state estimates."))
        }

        val sorted = sessions.filter { it.startTimeMillis <= actual.last().startTimeMillis }
            .sortedBy { it.startTimeMillis }
        val daily = fitnessEngine.calculateDailyHistory(sorted, actual.last().startTimeMillis)
        val fitness = daily.lastOrNull()?.fitness ?: FitnessMetrics(0f, 0f, 0f, 0f)
        val load = daily.lastOrNull()?.load ?: LoadMetrics(0f, 0f, 0f, 0f, 0f)
        val efficiency = fitnessEngine.calculateEfficiencyTrend(actual)
        val confidence = calculateConfidence(actual)
        val insights = insightGenerator.generateInsights(load, fitness, efficiency, confidence)
        val intelligence = TrainingIntelligence(
            currentState = TrainingState.MAINTAINING,
            stateDescription = "ATL, CTL, TSB and ACWR are descriptive load model outputs; no validated readiness or injury estimate is available.",
            readinessExplanation = "Insufficient validated outcome labels for a readiness score.",
            trendInsights = insights,
            mlRiskScore = 0f,
        )
        return TrainingTrends(
            readinessScore = null,
            vo2Max = null,
            loadMetrics = load,
            fitnessMetrics = fitness,
            insights = insights,
            efficiencyTrend = efficiency,
            confidence = confidence,
            physiologyProfile = PhysiologyProfile(),
            intelligence = intelligence,
        )
    }

    private fun calculateConfidence(actual: List<WorkoutSession>): DataConfidence {
        val spanDays = (actual.last().startTimeMillis - actual.first().startTimeMillis) / 86_400_000L
        return when {
            spanDays >= 28 && actual.size >= 10 -> DataConfidence.HIGH
            spanDays >= 10 && actual.size >= 4 -> DataConfidence.MEDIUM
            else -> DataConfidence.LOW
        }
    }
}
