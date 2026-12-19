package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*
import java.util.*
import kotlin.math.pow
import kotlin.math.sqrt

class TrainingIntelligenceEngine {

    fun buildIntelligence(
        sessions: List<WorkoutSession>,
        loadMetrics: LoadMetrics,
        fitnessMetrics: FitnessMetrics,
        @Suppress("UNUSED_PARAMETER") efficiencyTrend: List<EfficiencyPoint>,
        confidence: DataConfidence,
        mlRiskScore: Float = 0f,
        recoveryEndTimeMillis: Long? = null
    ): TrainingIntelligence {
        val actualWorkouts = sessions.filter { TrainingDataUtils.isActualWorkout(it) }
        val profile = calculatePhysiologyProfile(sessions)
        val state = determineTrainingState(loadMetrics, fitnessMetrics)
        val anomalies = detectAnomalies(sessions, profile)

        val classifications = actualWorkouts.associateBy({ it.sessionId }, { classifyEffort(it) })

        val aiContext = prepareAIInterpretationContext(
            state = state,
            load = loadMetrics,
            fitness = fitnessMetrics,
            anomalies = anomalies,
            profile = profile,
            actualWorkouts = actualWorkouts
        )
        val explanation = generateRefinedExplanation(aiContext)

        // Filter metabolic efficiency to submaximal aerobic sessions so high-intensity intervals
        // don't artificially depress metabolic/fat-oxidation efficiency.
        val avgMetabolicEfficiency = actualWorkouts.asSequence()
            .filter { (it.intensityFactor ?: 0.6f) in 0.35f..0.78f }
            .mapNotNull { it.metabolicEfficiency }
            .average()
            .takeIf { !it.isNaN() }
            ?.toFloat()
            ?: actualWorkouts.asSequence().mapNotNull { it.metabolicEfficiency }.average()
                .takeIf { !it.isNaN() }?.toFloat()

        val recommendedLoad = calculateRefinedLoadTarget(state, profile)
        val featureVector = generateAIFeatureVector(aiContext, fitnessMetrics, avgMetabolicEfficiency)
        val trendInsights = generateSmartTrendInsights(actualWorkouts, loadMetrics, fitnessMetrics, confidence, profile)

        return TrainingIntelligence(
            currentState = state,
            stateDescription = aiContext.stateSummary,
            readinessExplanation = explanation,
            trendInsights = trendInsights.sortedBy { it.priority },
            anomalies = anomalies,
            workoutClassifications = classifications,
            mlRiskScore = mlRiskScore,
            recoveryEndTimeMillis = recoveryEndTimeMillis,
            dailyLoadTarget = recommendedLoad,
            fuelEfficiencyScore = avgMetabolicEfficiency,
            aiInterpretationVector = featureVector
        )
    }

    private fun generateAIFeatureVector(
        context: AIContext,
        fitness: FitnessMetrics,
        metabolicScore: Float?
    ): AIFeatureVector {
        return AIFeatureVector(
            loadZScore = context.loadBalance,
            intensityEfficiency = context.efficiencyIndex,
            autonomicRefinement = context.hrvStability,
            cardiacDriftIndex = context.cardiacDrift,
            metabolicShift = metabolicScore ?: 0.5f,
            adaptationRate = fitness.ctlSlope,
            fatigueResidual = fitness.tsb
        )
    }

    private data class AIContext(
        val state: TrainingState,
        val stateSummary: String,
        val primaryFactors: List<String>,
        val loadBalance: Float,
        val efficiencyIndex: Float,
        val cardiacDrift: Float,
        val hrvStability: Float,
        val chronotypeAlignment: Float
    )

    private fun prepareAIInterpretationContext(
        state: TrainingState,
        load: LoadMetrics,
        fitness: FitnessMetrics,
        anomalies: List<AnomalySignal>,
        profile: PhysiologyProfile,
        actualWorkouts: List<WorkoutSession>
    ): AIContext {
        val factors = mutableListOf<String>()
        if (fitness.tsb < -10f) factors.add("cumulative fatigue")
        if (load.acwr > 1.3f) factors.add("rapid load escalation")
        if (anomalies.any { it.metric == "HRV" }) factors.add("autonomic suppression")
        if (anomalies.any { it.metric == "Resting Heart Rate" }) factors.add("elevated resting HR")

        val baseLoad = profile.typicalWeeklyLoad.mediumTerm28d?.takeIf { it > 0f } ?: 1f
        val currentEf = profile.avgEfficiency.shortTerm14d ?: 1f
        val baseEf = profile.avgEfficiency.mediumTerm28d?.takeIf { it > 0f } ?: 1f

        val latestActualSession = actualWorkouts.maxByOrNull { it.startTimeMillis }
        var alignment = 1.0f
        if (latestActualSession != null) {
            val calendar = Calendar.getInstance().apply { timeInMillis = latestActualSession.startTimeMillis }
            val hour = calendar[Calendar.HOUR_OF_DAY]
            if (hour !in 6..22) {
                alignment = 0.4f
                factors.add("circadian misalignment")
            }
        }

        val hrvShort = profile.hrvBaseline.shortTerm14d ?: 50f
        val hrvMedium = profile.hrvBaseline.mediumTerm28d?.takeIf { it > 0f } ?: 50f

        return AIContext(
            state = state,
            stateSummary = getRefinedStateDescription(state),
            primaryFactors = factors,
            loadBalance = load.acuteLoad / baseLoad,
            efficiencyIndex = currentEf / baseEf,
            cardiacDrift = if (anomalies.any { it.metric == "Heart Rate" }) 1f else 0f,
            hrvStability = hrvShort / hrvMedium,
            chronotypeAlignment = alignment
        )
    }

    private fun generateRefinedExplanation(context: AIContext): String {
        if (context.primaryFactors.isEmpty()) {
            return if (context.state == TrainingState.FRESH || context.state == TrainingState.RECOVERING) {
                "Your body has fully absorbed recent training. You are in a peak state for high intensity."
            } else {
                "Physiological markers are stable. Focus on maintaining consistency."
            }
        }
        val factorText = context.primaryFactors.joinToString(", ")
        return when (context.state) {
            TrainingState.OVERREACHING, TrainingState.FATIGUED ->
                "Readiness is restricted by $factorText. Prioritize rest and nutritional support."
            TrainingState.RECOVERING ->
                "Currently $factorText is still present, but your markers are trending toward recovery."
            TrainingState.FRESH ->
                "Despite some $factorText, your overall capacity is high. Great day for a challenge."
            else -> "Readiness is influenced by $factorText."
        }
    }

    private fun calculateRefinedLoadTarget(state: TrainingState, profile: PhysiologyProfile): Float? {
        val baseLoad = profile.typicalWeeklyLoad.mediumTerm28d?.div(7f) ?: return null
        return when (state) {
            TrainingState.FRESH -> baseLoad * 1.25f
            TrainingState.FATIGUED, TrainingState.OVERREACHING -> baseLoad * 0.4f
            else -> baseLoad
        }
    }

    private fun getRefinedStateDescription(state: TrainingState): String {
        return when (state) {
            TrainingState.FRESH -> "Supercompensated"
            TrainingState.PRODUCTIVE -> "Adaptation"
            TrainingState.FATIGUED -> "Functional Overreach"
            TrainingState.OVERREACHING -> "Critical"
            else -> "Maintaining"
        }
    }

    fun calculatePhysiologyProfile(sessions: List<WorkoutSession>): PhysiologyProfile {
        if (sessions.isEmpty()) return PhysiologyProfile()

        val actualWorkouts = sessions.filter { TrainingDataUtils.isActualWorkout(it) }
        val activeDays = actualWorkouts
            .map { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }
            .distinct()
            .sortedDescending()

        var streak = 0
        var currentDay = TrainingDataUtils.toLocalEpochDay(System.currentTimeMillis())
        for (day in activeDays) {
            if (day == currentDay || day == currentDay - 1) {
                streak++
                currentDay = day
            } else break
        }

        val realRhrSessions = sessions.filter { !TrainingDataUtils.isSyntheticRestDay(it) && !it.isRestingHrEstimated }
        val realHrvSessions = sessions.filter { !TrainingDataUtils.isSyntheticRestDay(it) && !it.isHrvEstimated }

        return PhysiologyProfile(
            rollingRestingHr = calculateBaselineSet(realRhrSessions) { it.restingHeartRate?.toFloat() },
            avgTrainingHr = calculateBaselineSet(actualWorkouts) { it.averageHeartRate },
            avgEfficiency = calculateBaselineSet(actualWorkouts) { s ->
                val ef = s.aerobicEfficiency?.takeIf { it > 0f }
                if (ef != null) return@calculateBaselineSet ef
                val hr = s.averageHeartRate ?: return@calculateBaselineSet null
                val pace = s.averagePaceMinPerKm ?: return@calculateBaselineSet null
                if (pace <= 0f || hr <= 0f) return@calculateBaselineSet null
                (1000f / pace) / hr
            },
            typicalWeeklyLoad = calculateBaselineSet(actualWorkouts, isWeeklyLoad = true) { it.trimpScore },
            hrvBaseline = calculateBaselineSet(realHrvSessions) { it.hrvRmssd },
            consistencyStreakDays = streak
        )
    }

    private fun calculateBaselineSet(
        sessions: List<WorkoutSession>,
        isWeeklyLoad: Boolean = false,
        selector: (WorkoutSession) -> Float?
    ): BaselineSnapshot {
        val now = System.currentTimeMillis()
        fun getStats(days: Int): Pair<Float?, Float?> {
            val cutoff = now - (days * 24L * 60L * 60L * 1000L)
            val filtered = sessions.filter { it.startTimeMillis >= cutoff }
            if (filtered.isEmpty()) return null to null

            val values = filtered.mapNotNull { selector(it)?.takeIf { v -> v.isFinite() } }
            if (values.isEmpty()) return null to null

            return if (isWeeklyLoad) {
                val totalLoad = values.sumOf { it.toDouble() }
                val firstTs = filtered.minOf { it.startTimeMillis }
                val elapsedWeeks = ((now - firstTs).toDouble() / (7.0 * 24.0 * 3600.0 * 1000.0))
                    .coerceIn(1.0, days / 7.0)
                (totalLoad / elapsedWeeks).toFloat() to null
            } else {
                val mean = values.average()
                val std = if (values.size >= 2) {
                    sqrt(values.map { (it - mean).pow(2.0) }.average()).toFloat()
                } else null
                mean.toFloat() to std
            }
        }

        val (s14, _) = getStats(14)
        val (s28, std28) = getStats(28)
        val (s42, _) = getStats(42)

        return BaselineSnapshot(
            shortTerm14d = s14,
            mediumTerm28d = s28,
            longTerm42d = s42,
            standardDeviation = std28
        )
    }

    private fun determineTrainingState(load: LoadMetrics, fitness: FitnessMetrics): TrainingState {
        val chronicLoad = load.chronicLoad.coerceAtLeast(1f)
        val acwr = load.acwr
        val tsb = fitness.tsb

        return when {
            acwr > 1.5f && chronicLoad > 25f -> TrainingState.OVERREACHING
            tsb < -25f -> TrainingState.FATIGUED
            tsb > 10f && acwr < 0.8f -> TrainingState.FRESH
            tsb in -10f..10f && acwr < 0.9f -> TrainingState.RECOVERING
            acwr in 0.8f..1.3f && tsb > -20f -> TrainingState.PRODUCTIVE
            else -> TrainingState.MAINTAINING
        }
    }

    fun detectAnomalies(sessions: List<WorkoutSession>, profile: PhysiologyProfile): List<AnomalySignal> {
        val anomalies = mutableListOf<AnomalySignal>()
        val latestActual = sessions.filter { TrainingDataUtils.isActualWorkout(it) }
            .maxByOrNull { it.startTimeMillis }

        if (latestActual != null) {
            val latestHr = latestActual.averageHeartRate ?: 0f
            val baselineHr = profile.avgTrainingHr.mediumTerm28d ?: 140f
            if (baselineHr > 0f && latestHr > baselineHr * 1.15f) {
                anomalies.add(AnomalySignal("Heart Rate", "Training HR was 15%+ higher than your 28-day baseline.", 2))
            }
        }

        val latestBiometric = sessions.filter { !TrainingDataUtils.isSyntheticRestDay(it) }
            .maxByOrNull { it.startTimeMillis }
        if (latestBiometric != null) {
            val hrvMean = profile.hrvBaseline.mediumTerm28d
            val hrvStd = profile.hrvBaseline.standardDeviation?.coerceAtLeast(3f) ?: 8f
            val latestHrv = if (!latestBiometric.isHrvEstimated) latestBiometric.hrvRmssd else null
            if (hrvMean != null && latestHrv != null && latestHrv < hrvMean - (1.5f * hrvStd)) {
                anomalies.add(AnomalySignal("HRV", "Morning HRV is significantly suppressed below your baseline.", 2))
            }

            val rhrMean = profile.rollingRestingHr.mediumTerm28d
            val latestRhr = if (!latestBiometric.isRestingHrEstimated) latestBiometric.restingHeartRate?.toFloat() else null
            if (rhrMean != null && latestRhr != null && latestRhr > rhrMean + 5f) {
                anomalies.add(AnomalySignal("Resting Heart Rate", "Resting HR is elevated by more than 5 bpm above baseline.", 2))
            }
        }

        return anomalies
    }

    private fun generateSmartTrendInsights(
        actualWorkouts: List<WorkoutSession>,
        load: LoadMetrics,
        fitness: FitnessMetrics,
        confidence: DataConfidence,
        profile: PhysiologyProfile
    ): List<TrainingInsight> {
        val insights = mutableListOf<TrainingInsight>()
        if (confidence == DataConfidence.LOW) return insights

        val effShort = profile.avgEfficiency.shortTerm14d ?: 0f
        val effLong = profile.avgEfficiency.longTerm42d ?: 0f
        if (effLong > 0f && effShort > effLong * 1.05f) {
            insights.add(TrainingInsight("Rising Fitness", "Cardiovascular efficiency is improving.", InsightType.ACHIEVEMENT, 2))
        }

        if (load.monotony > 2.0f) {
            insights.add(TrainingInsight("High Monotony", "Low variety in training load increases injury risk. Vary your intensity.", InsightType.WARNING, 1))
        }

        val lastActualSession = actualWorkouts.maxByOrNull { it.startTimeMillis }
        if (lastActualSession != null) {
            val daysSinceLast = (System.currentTimeMillis() - lastActualSession.startTimeMillis).toFloat() / (24 * 3600 * 1000L)
            if (daysSinceLast > 5.0f && fitness.ctl > 15f) {
                insights.add(TrainingInsight("Detraining Signal", "Extended inactivity is beginning to impact your chronic fitness levels.", InsightType.WARNING, 2))
            }

            if (daysSinceLast in 2.0f..4.0f && fitness.tsb > 5f && load.acwr < 0.8f) {
                insights.add(TrainingInsight("Prime Readiness", "Optimal recovery window reached. You are in a peak state for high intensity.", InsightType.ACHIEVEMENT, 1))
            }
        }

        return insights
    }

    fun classifyEffort(session: WorkoutSession): EffortContext {
        val zones = session.hrZoneDistribution ?: return EffortContext.UNKNOWN
        val total = (zones.zone1RecoverySec + zones.zone2AerobicSec + zones.zone3TempoSec + zones.zone4ThresholdSec + zones.zone5AnaerobicSec).toFloat()
        if (total == 0f) return EffortContext.UNKNOWN
        return when {
            (zones.zone5AnaerobicSec / total) > 0.15f -> EffortContext.INTERVAL
            (zones.zone1RecoverySec / total) > 0.60f -> EffortContext.RECOVERY
            else -> EffortContext.ENDURANCE
        }
    }
}
