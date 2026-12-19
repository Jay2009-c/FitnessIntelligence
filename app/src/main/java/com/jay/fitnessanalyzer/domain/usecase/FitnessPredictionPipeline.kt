package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.DailyFitnessSnapshot
import com.jay.fitnessanalyzer.domain.model.DataConfidence
import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.M4_RiskDay
import com.jay.fitnessanalyzer.domain.model.PhysiologyProfile
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Physiological input contract for per-session ML refinement.
 * Decouples domain calculations from the underlying model topology
 * (today's 6-model ensemble vs. a future unified neural network).
 */
data class SessionPredictionInput(
    val baseTrimp: Float,
    val prior24hTrimp: Float,
    val hrvRatio: Float,
    val thermalStress: Float,
    val cardiacDriftPercent: Float,
    val intensityRatio: Float,
    val sleepHours: Float,
    val deepSleepPct: Float,
    val remSleepPct: Float,
    val morningHrv: Float,
    val restingHrDelta: Float,
    val tsb: Float,
    val speedMpsToHrRatio: Float,
    val mechanicalLoad: Float,
    val gradePercent: Float,
    val cadenceConsistency: Float,
    val durationSeconds: Float,
    val age: Float,
    val weightKg: Float,
    val isMale: Boolean
)

data class SessionPredictionResult(
    val refinedTrimp: Float,
    val vo2EstimateRelative: Float,
    val recoveryHours: Float
)

/**
 * Physiological input contract for longitudinal readiness, risk, and load forecasting.
 */
data class TrendPredictionInput(
    val latestSession: WorkoutSession,
    val allSessions: List<WorkoutSession>,
    val actualWorkouts: List<WorkoutSession>,
    val daysSinceLastWorkout: Float,
    val loadMetrics: LoadMetrics,
    val fitnessMetrics: FitnessMetrics,
    val profile: PhysiologyProfile,
    val confidence: DataConfidence,
    val rawRiskSequence: List<M4_RiskDay>,
    val dailyLoadHistory: List<DailyFitnessSnapshot>,
    val baseAlgorithmicReadiness: Float
)

data class TrendPredictionResult(
    val trimpRefined: Float,
    val vo2Refined: Float,
    val recoveryHours: Float,
    val riskProbability: Float,
    val forecastTrimp3d: FloatArray,
    val readinessScore: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrendPredictionResult) return false
        return trimpRefined == other.trimpRefined &&
            vo2Refined == other.vo2Refined &&
            recoveryHours == other.recoveryHours &&
            riskProbability == other.riskProbability &&
            forecastTrimp3d.contentEquals(other.forecastTrimp3d) &&
            readinessScore == other.readinessScore
    }

    override fun hashCode(): Int {
        var result = trimpRefined.hashCode()
        result = 31 * result + vo2Refined.hashCode()
        result = 31 * result + recoveryHours.hashCode()
        result = 31 * result + riskProbability.hashCode()
        result = 31 * result + forecastTrimp3d.contentHashCode()
        result = 31 * result + readinessScore.hashCode()
        return result
    }
}

/**
 * Swappable ML inference contract.
 * Current implementation: [LegacyEnsemblePipeline] (6 TFLite models).
 * Future implementation: Unified neural network adapter implementing this interface.
 */
interface FitnessPredictionPipeline : AutoCloseable {
    fun predictSession(input: SessionPredictionInput): SessionPredictionResult
    fun predictTrends(input: TrendPredictionInput): TrendPredictionResult
    fun predictRiskFromSequence(rawSequence: List<M4_RiskDay>): Float
}

/**
 * Shared physiological utilities used across deterministic engines and ML adapters
 * so readiness and rolling normalization stay consistent everywhere.
 */
object PredictionMath {

    /**
     * Canonical deterministic readiness score (0..100) combining TSB, ACWR balance,
     * remaining recovery debt/hours, sleep quality, and autonomic HRV ratio.
     */
    fun computeAlgorithmicReadiness(
        tsb: Float,
        acwr: Float,
        dailyLoad: Float,
        remainingRecoveryHours: Float,
        sleepHours: Float,
        deepSleepPct: Float,
        remSleepPct: Float,
        hrvRatio: Float = 1.0f
    ): Float {
        val tsbComponent = ((tsb + 25f) / 50f).coerceIn(0f, 1f) * 35f
        val acwrPenalty = (abs(1f - acwr) * 18f).coerceIn(0f, 25f)
        val recoveryPenalty = (remainingRecoveryHours * 0.55f).coerceIn(0f, 30f)
        val acuteLoadPenalty = (dailyLoad * 0.08f).coerceIn(0f, 20f)
        val sleepQuality = (sleepHours * (0.5f + deepSleepPct + remSleepPct)).coerceIn(0f, 10f)
        val sleepBonus = (sleepQuality - 5f) * 2.5f
        val hrvBonus = ((hrvRatio - 1f) * 20f).coerceIn(-15f, 10f)

        val raw = 65f + tsbComponent - acwrPenalty - recoveryPenalty - acuteLoadPenalty + sleepBonus + hrvBonus
        return raw.coerceIn(0f, 100f)
    }

    /**
     * Normalizes an ordered risk history without leaking a day's own value into its
     * 28-day rolling baseline, clamping Z-scores to [-8, 8] and applying minimum std floors.
     */
    fun normalizeRiskSequence(rawSequence: List<M4_RiskDay>): List<M4_RiskDay> {
        if (rawSequence.isEmpty()) return emptyList()

        fun mean(values: List<Float>) = values.average().toFloat()
        fun std(values: List<Float>, average: Float, floor: Float): Float {
            if (values.size < 2) return 1f
            return sqrt(values.map { (it - average) * (it - average) }.average())
                .toFloat().coerceAtLeast(floor)
        }

        fun baseline(window: List<M4_RiskDay>): Pair<M4_RiskDay, M4_RiskDay> {
            if (window.size < 2) {
                return M4_RiskDay(1f, 1f, 0f, 0f, 0f, 0f, 0f) to
                    M4_RiskDay(1f, 1f, 1f, 1f, 1f, 1f, 1f)
            }
            val acwr = window.map { it.acwr }
            val monotony = window.map { it.monotony }
            val strain = window.map { it.strain }
            val ctlSlope = window.map { it.ctlSlope }
            val efficiency = window.map { it.efficiencyDecay }
            val autonomic = window.map { it.autonomicInstability }
            val loadJump = window.map { it.loadJump }
            val averages = M4_RiskDay(
                mean(acwr), mean(monotony), mean(strain), mean(ctlSlope),
                mean(efficiency), mean(autonomic), mean(loadJump)
            )
            val deviations = M4_RiskDay(
                std(acwr, averages.acwr, 0.1f),
                std(monotony, averages.monotony, 0.2f),
                std(strain, averages.strain, 10f),
                std(ctlSlope, averages.ctlSlope, 0.1f),
                std(efficiency, averages.efficiencyDecay, 0.05f),
                std(autonomic, averages.autonomicInstability, 1f),
                std(loadJump, averages.loadJump, 0.1f)
            )
            return averages to deviations
        }

        return rawSequence.mapIndexed { index, day ->
            val history = rawSequence.subList((index - 28).coerceAtLeast(0), index)
            val (mean, std) = baseline(history)
            normalizeRiskDay(day, mean, std)
        }
    }

    fun normalizeRiskDay(raw: M4_RiskDay, mean: M4_RiskDay, std: M4_RiskDay): M4_RiskDay {
        fun zScore(v: Float, m: Float, s: Float): Float {
            val finiteV = if (v.isFinite()) v else m
            val d = if (abs(s) < 1e-6f) 1f else s
            return ((finiteV - m) / d).coerceIn(-8f, 8f)
        }
        return M4_RiskDay(
            acwr = zScore(raw.acwr, mean.acwr, std.acwr),
            monotony = zScore(raw.monotony, mean.monotony, std.monotony),
            strain = zScore(raw.strain, mean.strain, std.strain),
            ctlSlope = zScore(raw.ctlSlope, mean.ctlSlope, std.ctlSlope),
            efficiencyDecay = zScore(raw.efficiencyDecay, mean.efficiencyDecay, std.efficiencyDecay),
            autonomicInstability = zScore(raw.autonomicInstability, mean.autonomicInstability, std.autonomicInstability),
            loadJump = zScore(raw.loadJump, mean.loadJump, std.loadJump)
        )
    }
}
