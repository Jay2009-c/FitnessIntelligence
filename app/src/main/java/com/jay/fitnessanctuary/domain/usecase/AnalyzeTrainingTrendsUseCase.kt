package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.model.*
import com.jay.fitnessanctuary.domain.model.state.PersistedDailyLoadState
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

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
    /** Dashboard projection from persisted deterministic states; never derives load from workouts. */
    fun executeFromPersisted(sessions: List<WorkoutSession>, rows: List<PersistedDailyLoadState>): TrainingTrends {
        val latestSnapshotAsOf = rows.maxOfOrNull { it.asOfTimestampMillis }
        val ordered = rows.filter { it.asOfTimestampMillis == latestSnapshotAsOf }.sortedBy { it.dayKey }
        val last = ordered.filter { it.loadChannel == "BANISTER_TRIMP" }.maxByOrNull { it.dayKey }
        val values = last?.let { runCatching { Gson().fromJson<Map<String, Double>>(it.fitnessFatigueState, object : TypeToken<Map<String, Double>>() {}.type) }.getOrNull() }.orEmpty()
        val atl = last?.cardioLoadState
        val ctl28 = values["ctl28"]
        val ctl42 = values["ctl42"]
        val tsb = values["tsb"]
        val valid = atl != null && ctl28 != null && ctl42 != null && tsb != null
        val load = LoadMetrics(atl?.toFloat() ?: 0f, ctl42?.toFloat() ?: 0f,
            if (valid && ctl28!! > 0) (atl!! / ctl28).toFloat() else 0f, 0f, 0f)
        val fitness = FitnessMetrics(ctl42?.toFloat() ?: 0f, ctl28?.toFloat() ?: 0f, atl?.toFloat() ?: 0f, tsb?.toFloat() ?: 0f)
        val actual = sessions.filter { TrainingDataUtils.isActualWorkout(it) }.sortedBy { it.startTimeMillis }
        val explanatory = if (valid) "Persisted deterministic load state from ${last?.dayKey}." else "No sufficient persisted load snapshot is available."
        val channels = ordered.filter { it.loadChannel != "NO_CHANNELS" }.groupBy { "${it.loadChannel}:${it.modalityKey}" }.mapValues { (_, history) ->
            val row = history.maxBy { it.dayKey }
            val unit = when (row.loadChannel) {
                "RUNNING_DISTANCE", "CYCLING_DISTANCE" -> "km"
                "CYCLING_POWER" -> "kJ"
                else -> "AU"
            }
            ChannelLoadSummary(row.modalityKey, row.dailyLoad, row.atl7, row.ctl28, row.ctl42, row.tsb, row.acwr,
                row.observationStatus, row.initializing, unit)
        }
        return TrainingTrends(null, null, load, fitness,
            listOf(TrainingInsight(if (valid) "Persisted training load" else "Load unavailable", explanatory, InsightType.INFO, 5)),
            calculateEfficiency(actual), DataConfidence.LOW, PhysiologyProfile(),
            TrainingIntelligence(currentState = TrainingState.MAINTAINING,
                stateDescription = explanatory, readinessExplanation = "No validated readiness outcome is available."),
            workloadChannels = channels, loadStateAvailable = valid)
    }

    private fun calculateEfficiency(sessions: List<WorkoutSession>) = fitnessEngine.calculateEfficiencyTrend(sessions)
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
