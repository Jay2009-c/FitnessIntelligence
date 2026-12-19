package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*
import kotlin.math.roundToInt

/**
 * Longitudinal training analysis orchestrator.
 * Computes fitness/load trends in a single O(N + D) pass and delegates ML inference
 * to [FitnessPredictionPipeline] so the underlying model architecture can be swapped cleanly.
 */
class AnalyzeTrainingTrendsUseCase(
    private val pipeline: FitnessPredictionPipeline,
    private val loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
    private val insightGenerator: InsightGenerator = InsightGenerator(),
    private val intelligenceEngine: TrainingIntelligenceEngine = TrainingIntelligenceEngine(),
    private val simulationEngine: SimulationEngine = SimulationEngine(pipeline, fitnessEngine),
    private val loadForecaster: LoadForecaster = LoadForecaster()
) {

    constructor(
        ensemble: EnsembleInferenceEngine,
        loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
        fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
        insightGenerator: InsightGenerator = InsightGenerator(),
        intelligenceEngine: TrainingIntelligenceEngine = TrainingIntelligenceEngine(),
        simulationEngine: SimulationEngine = SimulationEngine(ensemble, loadAnalyzer, fitnessEngine),
        loadForecaster: LoadForecaster = LoadForecaster()
    ) : this(
        pipeline = LegacyEnsemblePipeline(ensemble),
        loadAnalyzer = loadAnalyzer,
        fitnessEngine = fitnessEngine,
        insightGenerator = insightGenerator,
        intelligenceEngine = intelligenceEngine,
        simulationEngine = simulationEngine,
        loadForecaster = loadForecaster
    )

    fun execute(sessions: List<WorkoutSession>): TrainingTrends {
        val actualWorkouts = sessions.filter { TrainingDataUtils.isActualWorkout(it) }
        val filledSessions = TrainingDataUtils.fillTrainingGaps(sessions)
        if (filledSessions.isEmpty() || actualWorkouts.isEmpty()) {
            return TrainingTrends(
                readinessScore = 100,
                vo2Max = 0f,
                loadMetrics = LoadMetrics(0f, 0f, 0f, 0f, 0f, 0f),
                fitnessMetrics = FitnessMetrics(0f, 0f, 0f, 0f),
                insights = emptyList(),
                efficiencyTrend = emptyList(),
                confidence = DataConfidence.LOW,
                physiologyProfile = PhysiologyProfile(),
                intelligence = TrainingIntelligence(
                    currentState = TrainingState.FRESH,
                    stateDescription = "Log your first workout to begin analysis."
                )
            )
        }

        val sortedSessions = filledSessions.sortedBy { it.startTimeMillis }
        val sortedActual = actualWorkouts.sortedBy { it.startTimeMillis }

        val dailyHistory = fitnessEngine.calculateDailyHistory(sortedSessions)
        val latestSnapshot = dailyHistory.lastOrNull()
        val fitnessMetrics = latestSnapshot?.fitness ?: fitnessEngine.calculateFitnessMetrics(sortedSessions)
        val loadMetrics = latestSnapshot?.load ?: loadAnalyzer.calculateLoadMetrics(sortedSessions, fitnessMetrics)

        val efficiencyTrend = fitnessEngine.calculateEfficiencyTrend(sortedActual)
        val profile = intelligenceEngine.calculatePhysiologyProfile(sortedSessions)
        val confidence = calculateConfidence(sortedActual)

        val lastActualWorkout = sortedActual.last()
        val now = System.currentTimeMillis()
        val daysSinceLastWorkout = ((now - lastActualWorkout.startTimeMillis).coerceAtLeast(0L)).toFloat() /
            (24L * 3600L * 1000L)

        // Prefer today's biometric entry (if sleep/HRV was synced today) for sleep & HRV context,
        // while keeping workout timing anchored to lastActualWorkout.
        val latestBiometric = sortedSessions
            .filter { !TrainingDataUtils.isSyntheticRestDay(it) }
            .maxByOrNull { it.startTimeMillis } ?: lastActualWorkout

        val remainingRecoveryHours = lastActualWorkout.estimatedRecoveryHours
            ?.let { totalRec ->
                val elapsedHours = ((now - lastActualWorkout.endTimeMillis).coerceAtLeast(0L)).toFloat() / 3_600_000f
                (totalRec - elapsedHours).coerceAtLeast(0f)
            }
            ?: 0f

        val hrvBaseline = profile.hrvBaseline.mediumTerm28d?.takeIf { it > 0f } ?: 50f
        val hrvRatio = if (!latestBiometric.isHrvEstimated && latestBiometric.hrvRmssd != null) {
            (latestBiometric.hrvRmssd / hrvBaseline).coerceIn(0.25f, 2f)
        } else 1.0f

        val todayDailyLoad = if (daysSinceLastWorkout < 1.0f) {
            latestSnapshot?.dailyTrimp ?: (lastActualWorkout.trimpScore ?: 0f)
        } else 0f

        val algorithmicReadiness = PredictionMath.computeAlgorithmicReadiness(
            tsb = fitnessMetrics.tsb,
            acwr = loadMetrics.acwr,
            dailyLoad = todayDailyLoad,
            remainingRecoveryHours = remainingRecoveryHours,
            sleepHours = latestBiometric.sleepHours ?: 7.5f,
            deepSleepPct = latestBiometric.deepSleepPct ?: 0.25f,
            remSleepPct = latestBiometric.remSleepPct ?: 0.20f,
            hrvRatio = hrvRatio
        )

        val rawRiskSequence = buildRawRiskSequence(sortedSessions, dailyHistory)

        val predictionResult = pipeline.predictTrends(
            TrendPredictionInput(
                latestSession = latestBiometric,
                allSessions = sortedSessions,
                actualWorkouts = sortedActual,
                daysSinceLastWorkout = daysSinceLastWorkout,
                loadMetrics = loadMetrics,
                fitnessMetrics = fitnessMetrics,
                profile = profile,
                confidence = confidence,
                rawRiskSequence = rawRiskSequence,
                dailyLoadHistory = dailyHistory,
                baseAlgorithmicReadiness = algorithmicReadiness
            )
        )

        val finalReadiness = predictionResult.readinessScore.roundToInt().coerceIn(0, 100)
        val mlRiskScore = if (daysSinceLastWorkout > 2.0f) {
            predictionResult.riskProbability * 0.2f
        } else {
            predictionResult.riskProbability
        }

        val decayedVo2 = fitnessEngine.getDecayedVo2Max(sortedActual)
        val refinedVo2 = predictionResult.vo2Refined.coerceIn(15f, 90f)
        val finalVo2Max = if (decayedVo2 > 0f) {
            if (daysSinceLastWorkout < 3f) {
                (refinedVo2 * 0.35f) + (decayedVo2 * 0.65f)
            } else {
                decayedVo2
            }
        } else {
            refinedVo2
        }

        val predictedImpacts = simulationEngine.simulateImpact(sortedSessions, loadMetrics, fitnessMetrics)

        val forecastAcwr = loadForecaster.predictWithModelForecast(
            mlForecastTrimp = predictionResult.forecastTrimp3d,
            currentLoad = loadMetrics
        )
        val extraInsights = mutableListOf<TrainingInsight>()
        if (forecastAcwr > 1.4f && loadMetrics.chronicLoad > 15f) {
            extraInsights.add(
                TrainingInsight(
                    "Future Load Risk",
                    "Predicted load for upcoming sessions may push ACWR above safe limits.",
                    InsightType.WARNING,
                    1
                )
            )
        }

        val recoveryEndTimeMillis = lastActualWorkout.estimatedRecoveryHours
            ?.takeIf { it > 0 }
            ?.let { recoveryHours ->
                lastActualWorkout.endTimeMillis + recoveryHours * 60L * 60L * 1000L
            }
            ?.takeIf { it > now }

        val intelligence = intelligenceEngine.buildIntelligence(
            sessions = sortedSessions,
            loadMetrics = loadMetrics,
            fitnessMetrics = fitnessMetrics,
            efficiencyTrend = efficiencyTrend,
            confidence = confidence,
            mlRiskScore = mlRiskScore,
            recoveryEndTimeMillis = recoveryEndTimeMillis
        ).copy(predictedReadinessImpact = predictedImpacts)

        val baseInsights = insightGenerator.generateInsights(loadMetrics, fitnessMetrics, efficiencyTrend, confidence)

        return TrainingTrends(
            readinessScore = finalReadiness,
            vo2Max = finalVo2Max,
            loadMetrics = loadMetrics,
            fitnessMetrics = fitnessMetrics,
            insights = (baseInsights + intelligence.trendInsights + extraInsights).sortedBy { it.priority },
            efficiencyTrend = efficiencyTrend,
            confidence = confidence,
            physiologyProfile = profile,
            intelligence = intelligence
        )
    }

    private fun buildRawRiskSequence(
        sessions: List<WorkoutSession>,
        dailyHistory: List<DailyFitnessSnapshot>
    ): List<M4_RiskDay> {
        val window = dailyHistory.takeLast(49)
        return window.map { snap ->
            val endOfDayTs = snap.dayStartMillis + (24L * 3600L * 1000L) - 1L
            M4_RiskDay(
                acwr = snap.load.acwr,
                monotony = snap.load.monotony,
                strain = snap.load.strain,
                ctlSlope = snap.fitness.ctlSlope,
                efficiencyDecay = fitnessEngine.calculateEfficiencyDecay(sessions, endOfDayTs),
                autonomicInstability = fitnessEngine.calculateAutonomicInstability(sessions, endOfDayTs),
                loadJump = fitnessEngine.calculateLoadJump(sessions, endOfDayTs)
            )
        }
    }

    private fun calculateConfidence(actualWorkouts: List<WorkoutSession>): DataConfidence {
        if (actualWorkouts.isEmpty()) return DataConfidence.LOW

        val now = System.currentTimeMillis()
        val twentyEightDaysAgo = now - (28L * 24L * 3600L * 1000L)
        val activeWorkoutDays28d = actualWorkouts
            .filter { it.startTimeMillis >= twentyEightDaysAgo }
            .map { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }
            .distinct()
            .size

        val firstTs = actualWorkouts.minOf { it.startTimeMillis }
        val spanDays = (now - firstTs) / (24L * 3600L * 1000L)

        return when {
            spanDays >= 28 && activeWorkoutDays28d >= 10 -> DataConfidence.HIGH
            spanDays >= 10 && activeWorkoutDays28d >= 4 -> DataConfidence.MEDIUM
            else -> DataConfidence.LOW
        }
    }
}
