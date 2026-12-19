package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.EffortContext
import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.M4_RiskDay
import com.jay.fitnessanalyzer.domain.model.WorkoutSession

/**
 * Simulates the readiness impact (delta) of hypothetical workouts relative to the
 * athlete's current physiological baseline and fitness level.
 */
class SimulationEngine(
    private val pipeline: FitnessPredictionPipeline,
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine(),
    private val windowProvider: FeatureWindowProvider = FeatureWindowProvider(fitnessEngine)
) {

    constructor(
        ensemble: EnsembleInferenceEngine,
        @Suppress("UNUSED_PARAMETER") loadAnalyzer: TrainingLoadAnalyzer = TrainingLoadAnalyzer(),
        fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
    ) : this(LegacyEnsemblePipeline(ensemble), fitnessEngine, FeatureWindowProvider(fitnessEngine))

    fun simulateImpact(
        sessions: List<WorkoutSession>,
        load: LoadMetrics,
        fitness: FitnessMetrics
    ): Map<String, Int> {
        val rawHistory = windowProvider.prepareRawTemporalSequence(sessions, windowSize = 49)
        val baselineReadiness = computeCurrentBaselineReadiness(sessions, load, fitness, rawHistory)

        val testContexts = listOf(
            EffortContext.RECOVERY,
            EffortContext.ENDURANCE,
            EffortContext.THRESHOLD,
            EffortContext.INTERVAL
        )

        return testContexts.associate { context ->
            val postWorkoutReadiness = calculateSimulatedReadiness(
                context = context,
                sessions = sessions,
                load = load,
                fitness = fitness,
                rawHistory = rawHistory
            )
            context.name to (postWorkoutReadiness - baselineReadiness)
        }
    }

    private fun computeCurrentBaselineReadiness(
        sessions: List<WorkoutSession>,
        load: LoadMetrics,
        fitness: FitnessMetrics,
        rawHistory: List<M4_RiskDay>
    ): Int {
        val latest = sessions.maxByOrNull { it.startTimeMillis }
        val baseScore = PredictionMath.computeAlgorithmicReadiness(
            tsb = fitness.tsb,
            acwr = load.acwr,
            dailyLoad = 0f,
            remainingRecoveryHours = latest?.estimatedRecoveryHours?.toFloat() ?: 0f,
            sleepHours = latest?.sleepHours ?: 7.5f,
            deepSleepPct = latest?.deepSleepPct ?: 0.25f,
            remSleepPct = latest?.remSleepPct ?: 0.20f
        )
        val currentRisk = if (rawHistory.isNotEmpty()) {
            pipeline.predictRiskFromSequence(rawHistory)
        } else 0f
        return (baseScore - (currentRisk * 25f)).toInt().coerceIn(0, 100)
    }

    private fun calculateSimulatedReadiness(
        context: EffortContext,
        sessions: List<WorkoutSession>,
        load: LoadMetrics,
        fitness: FitnessMetrics,
        rawHistory: List<M4_RiskDay>
    ): Int {
        val referenceLoad = fitness.ctl28.coerceAtLeast(25f)
        val typicalTrimp = when (context) {
            EffortContext.RECOVERY -> referenceLoad * 0.55f
            EffortContext.ENDURANCE -> referenceLoad * 1.00f
            EffortContext.THRESHOLD -> referenceLoad * 1.45f
            EffortContext.INTERVAL -> referenceLoad * 1.85f
            else -> referenceLoad * 0.85f
        }.coerceIn(25f, 350f)

        val simulatedAcute = fitness.atl + (typicalTrimp - fitness.atl) / 7f
        val simulatedChronic28 = fitness.ctl28 + (typicalTrimp - fitness.ctl28) / 28f
        val simulatedChronic42 = fitness.ctl + (typicalTrimp - fitness.ctl) / 42f

        val simulatedAcwr = if (simulatedChronic28 > 1f) simulatedAcute / simulatedChronic28 else 1.0f
        val simulatedTsb = simulatedChronic42 - simulatedAcute
        val loadJump = ((typicalTrimp - fitness.atl) / fitness.atl.coerceAtLeast(10f)).coerceIn(-1f, 5f)
        val now = System.currentTimeMillis()

        val simulatedFeatures = M4_RiskDay(
            acwr = simulatedAcwr,
            monotony = load.monotony,
            strain = load.strain + (typicalTrimp * load.monotony),
            ctlSlope = fitness.ctlSlope,
            efficiencyDecay = fitnessEngine.calculateEfficiencyDecay(sessions, now),
            autonomicInstability = fitnessEngine.calculateAutonomicInstability(sessions, now),
            loadJump = loadJump
        )

        val risk = pipeline.predictRiskFromSequence(rawHistory + simulatedFeatures)

        val latest = sessions.maxByOrNull { it.startTimeMillis }
        val estimatedAddedRecovery = (typicalTrimp / 8f).coerceIn(4f, 48f)
        val baseScore = PredictionMath.computeAlgorithmicReadiness(
            tsb = simulatedTsb,
            acwr = simulatedAcwr,
            dailyLoad = typicalTrimp,
            remainingRecoveryHours = estimatedAddedRecovery,
            sleepHours = latest?.sleepHours ?: 7.5f,
            deepSleepPct = latest?.deepSleepPct ?: 0.25f,
            remSleepPct = latest?.remSleepPct ?: 0.20f
        )

        return (baseScore - (risk * 25f)).toInt().coerceIn(0, 100)
    }
}
