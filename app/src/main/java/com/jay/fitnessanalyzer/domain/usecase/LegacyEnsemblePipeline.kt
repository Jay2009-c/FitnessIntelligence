package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.DailyFitnessSnapshot
import com.jay.fitnessanalyzer.domain.model.DataConfidence
import com.jay.fitnessanalyzer.domain.model.M1_TrimpInput
import com.jay.fitnessanalyzer.domain.model.M2_Vo2Input
import com.jay.fitnessanalyzer.domain.model.M3_RecoveryInput
import com.jay.fitnessanalyzer.domain.model.M4_RiskDay
import com.jay.fitnessanalyzer.domain.model.M5_ForecastDay
import com.jay.fitnessanalyzer.domain.model.M6_GlobalInput
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/**
 * Adapter around the legacy 6-model TFLite ensemble (M1 -> M6).
 * Aligns physiological domain units with each model's .scaler.json contract and
 * provides bounded physics-first fallbacks so out-of-distribution outputs cannot
 * destabilize user metrics.
 *
 * When the unified neural network is ready, implement [FitnessPredictionPipeline]
 * with a new adapter class and swap the binding in MainActivity and DataSyncWorker.
 */
class LegacyEnsemblePipeline(
    private val ensemble: EnsembleInferenceEngine
) : FitnessPredictionPipeline {

    override fun predictSession(input: SessionPredictionInput): SessionPredictionResult {
        val m1Input = M1_TrimpInput(
            rawTrimp = input.baseTrimp,
            hrvDelta = input.hrvRatio.coerceIn(0.25f, 2f),
            thermalStress = input.thermalStress.coerceIn(0f, 1f),
            // trimp_neural_refiner.scaler.json expects a ratio (mean ~ 1.12), not a percent.
            cardiacDrift = (1f + input.cardiacDriftPercent / 100f).coerceIn(0.75f, 1.50f),
            intensityRatio = input.intensityRatio.coerceIn(0.05f, 0.98f),
            sleepDebt = (8f - input.sleepHours).coerceIn(0f, 8f)
        )

        val m2Input = M2_Vo2Input(
            speedToHrRatio = input.speedMpsToHrRatio.coerceIn(0f, 0.25f),
            mechanicalEfficiency = (input.mechanicalLoad / 100f).coerceIn(0f, 1f),
            gradeFactor = input.gradePercent.coerceIn(-20f, 30f),
            // vo2max_ensemble_refiner.scaler.json expects ~6.85 +/- 2.61 scale for cadence_consistency.
            cadenceConsistency = (input.cadenceConsistency * 8f).coerceIn(1f, 12f),
            duration = input.durationSeconds.coerceAtLeast(60f),
            age = input.age.coerceIn(13f, 95f),
            weight = input.weightKg.coerceIn(30f, 200f),
            gender = if (input.isMale) 1f else 0f
        )

        val m3Input = M3_RecoveryInput(
            cumulativeTrimp = (input.prior24hTrimp + input.baseTrimp).coerceAtLeast(0f),
            sleepDurationHours = input.sleepHours.coerceIn(0f, 16f),
            deepSleepPct = input.deepSleepPct.coerceIn(0.02f, 0.6f),
            remSleepPct = input.remSleepPct.coerceIn(0.02f, 0.6f),
            morningHrv = input.morningHrv.coerceIn(5f, 200f),
            restingHrDelta = input.restingHrDelta.coerceIn(-15f, 25f),
            tsb = input.tsb
        )

        val (trimpRefined, vo2Raw, recoveryRaw) = runCatching {
            ensemble.runSessionInference(m1Input, m2Input, m3Input)
        }.getOrElse {
            Triple(input.baseTrimp, 0f, 0f)
        }

        val vo2Relative = if (vo2Raw > 150f) vo2Raw / input.weightKg.coerceAtLeast(30f) else vo2Raw
        return SessionPredictionResult(
            refinedTrimp = trimpRefined,
            vo2EstimateRelative = vo2Relative,
            recoveryHours = recoveryRaw
        )
    }

    override fun predictTrends(input: TrendPredictionInput): TrendPredictionResult {
        val latest = input.latestSession
        val isRestDay = !TrainingDataUtils.isActualWorkout(latest) || input.daysSinceLastWorkout >= 1.0f
        val dist = if (isRestDay) 0f else (latest.distanceMeters ?: 0f).coerceAtLeast(10f)
        val gradePercent = if (!isRestDay && dist > 100f) {
            ((latest.elevationGainedMeters ?: 0f) / dist * 100f).coerceIn(-20f, 30f)
        } else 0f

        val avgHr = (latest.averageHeartRate ?: 120f).coerceAtLeast(40f)
        val speedMps = if (!isRestDay && latest.durationSeconds > 0) (latest.distanceMeters ?: 0f) / latest.durationSeconds else 0f
        val speedToHr = if (!isRestDay && speedMps > 0f) speedMps / avgHr else 0f
        val maxHr = (latest.estimatedMaxHeartRate?.toFloat() ?: 190f).coerceAtLeast(120f)

        val hrvBaseline = input.profile.hrvBaseline.mediumTerm28d?.takeIf { it > 0f } ?: 50f
        val hrvRatio = ((latest.hrvRmssd ?: hrvBaseline) / hrvBaseline).coerceIn(0.25f, 2f)
        val rhrBaseline = input.profile.rollingRestingHr.mediumTerm28d?.takeIf { it > 0f } ?: 60f
        val signedRhrDelta = ((latest.restingHeartRate?.toFloat() ?: rhrBaseline) - rhrBaseline).coerceIn(-15f, 25f)

        val m1Input = M1_TrimpInput(
            rawTrimp = if (isRestDay) 0f else (latest.banisterTrimp ?: latest.trimpScore ?: 0f),
            hrvDelta = hrvRatio,
            thermalStress = if (isRestDay) 0f else (((latest.heatIndex ?: 15f) - 15f) / 20f).coerceIn(0f, 1f),
            cardiacDrift = if (isRestDay) 1.0f else (1f + (latest.heartRateDriftPercent ?: 0f) / 100f).coerceIn(0.75f, 1.50f),
            intensityRatio = if (isRestDay) 0f else (avgHr / maxHr).coerceIn(0.05f, 0.98f),
            sleepDebt = (8f - (latest.sleepHours ?: 8f)).coerceIn(0f, 8f)
        )

        val weight = (latest.weightKg ?: 70f).coerceIn(30f, 200f)
        val m2Input = M2_Vo2Input(
            speedToHrRatio = speedToHr.coerceIn(0f, 0.25f),
            mechanicalEfficiency = if (isRestDay) 0f else ((latest.mechanicalLoad ?: 0f) / 100f).coerceIn(0f, 1f),
            gradeFactor = gradePercent,
            cadenceConsistency = ((latest.cadenceConsistency ?: 0.85f) * 8f).coerceIn(1f, 12f),
            duration = if (isRestDay) 0f else latest.durationSeconds.toFloat(),
            age = (latest.age?.toFloat() ?: 30f).coerceIn(13f, 95f),
            weight = weight,
            gender = if (latest.isMale == true) 1f else 0f
        )

        val cumulative24h = cumulativeTrimp24h(latest, input.actualWorkouts)
        val m3Input = M3_RecoveryInput(
            cumulativeTrimp = cumulative24h,
            sleepDurationHours = latest.sleepHours ?: 8f,
            deepSleepPct = latest.deepSleepPct ?: 0.25f,
            remSleepPct = latest.remSleepPct ?: 0.20f,
            morningHrv = latest.hrvRmssd ?: hrvBaseline,
            restingHrDelta = signedRhrDelta,
            tsb = input.fitnessMetrics.tsb
        )

        val normalizedRiskSeq = PredictionMath.normalizeRiskSequence(input.rawRiskSequence).takeLast(21)
        val forecastSequence = buildForecastSequence(input.actualWorkouts, input.dailyLoadHistory)

        val baseGlobalInput = M6_GlobalInput(
            riskProbability = 0f,
            predictedRecovery = 0f,
            algorithmicReadiness = input.baseAlgorithmicReadiness,
            // global_correction_layer.scaler.json expects ~0.395 +/- 0.689 normalized streak.
            consistencyStreak = (input.profile.consistencyStreakDays / 21f).coerceIn(0f, 2f),
            confidenceScore = when (input.confidence) {
                DataConfidence.HIGH -> 1.0f
                DataConfidence.MEDIUM -> 0.66f
                DataConfidence.LOW -> 0.33f
            },
            trimpRefined = 0f,
            vo2Refined = 0f,
            forecastTrimp1 = 0f,
            forecastTrimp2 = 0f,
            forecastTrimp3 = 0f,
            age = latest.age?.toFloat() ?: 30f,
            weight = weight,
            gender = if (latest.isMale == true) 1f else 0f,
            height = latest.heightCm ?: 175f,
            trainingAge = trainingAgeYears(input.actualWorkouts),
            fitness = input.fitnessMetrics.ctl,
            recoverySpeed = recoverySpeed(input.actualWorkouts),
            heatTolerance = heatTolerance(input.actualWorkouts),
            injuryProneness = injuryRiskProxy(input.actualWorkouts),
            restHr = rhrBaseline,
            maxHr = maxHr,
            baselineRmssd = hrvBaseline,
            baselineVo2 = input.actualWorkouts.mapNotNull { it.estimatedVo2Max }.takeLast(28)
                .average().toFloat().takeIf { !it.isNaN() } ?: 45f,
            chronotype = chronotype(input.actualWorkouts)
        )

        val fallbackVo2 = latest.estimatedVo2Max ?: baseGlobalInput.baselineVo2
        val fallbackRecovery = latest.estimatedRecoveryHours?.toFloat() ?: 0f

        val result = runCatching {
            ensemble.runSequentialInference(
                trimpInput = m1Input,
                vo2Input = m2Input,
                recoveryInput = m3Input,
                riskSequence = normalizedRiskSeq,
                forecastSequence = forecastSequence,
                baseGlobalInput = baseGlobalInput
            )
        }.getOrElse {
            EnsembleReadinessResult(
                trimpRefined = m1Input.rawTrimp.coerceAtLeast(0f),
                vo2Refined = fallbackVo2,
                recoveryHours = fallbackRecovery,
                riskProbability = 0f,
                forecastTrimp = FloatArray(3),
                readinessScore = input.baseAlgorithmicReadiness
            )
        }

        // Blend ML readiness with physics-based readiness so frozen model artifacts cannot swing wildly.
        val rawMlReadiness = result.readinessScore.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(0f, 100f)
            ?: input.baseAlgorithmicReadiness
        val blendedReadiness = ((input.baseAlgorithmicReadiness * 0.65f) + (rawMlReadiness * 0.35f))
            .coerceIn(0f, 100f)

        val boundedRisk = result.riskProbability.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val vo2Rel = if (result.vo2Refined > 150f) result.vo2Refined / weight else result.vo2Refined

        return TrendPredictionResult(
            trimpRefined = result.trimpRefined.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: m1Input.rawTrimp,
            vo2Refined = vo2Rel.takeIf { it.isFinite() && it in 15f..90f } ?: fallbackVo2,
            recoveryHours = result.recoveryHours.takeIf { it.isFinite() }?.coerceIn(0f, 120f) ?: fallbackRecovery,
            riskProbability = boundedRisk,
            forecastTrimp3d = result.forecastTrimp.map { v ->
                if (v.isFinite()) v.coerceIn(0f, 600f) else 0f
            }.toFloatArray(),
            readinessScore = blendedReadiness
        )
    }

    override fun predictRiskFromSequence(rawSequence: List<M4_RiskDay>): Float {
        val normalized = PredictionMath.normalizeRiskSequence(rawSequence).takeLast(21)
        return runCatching {
            ensemble.runM4(normalized).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        }.getOrDefault(0f)
    }

    override fun close() {
        ensemble.close()
    }

    private fun buildForecastSequence(
        actualWorkouts: List<WorkoutSession>,
        dailyHistory: List<DailyFitnessSnapshot>
    ): List<M5_ForecastDay> {
        val window = dailyHistory.takeLast(21)
        if (window.isEmpty()) return emptyList()

        val dayMillis = 24L * 3600L * 1000L
        val modalHour = chronotype(actualWorkouts) * 24f
        val workoutsByDay = actualWorkouts.groupBy { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }

        var lastWorkoutDay: Long? = null
        return window.map { snap ->
            val dayWorkouts = workoutsByDay[snap.epochDay].orEmpty()
            val primaryWorkout = dayWorkouts.maxByOrNull { it.durationSeconds }

            val hour = if (primaryWorkout != null) {
                Calendar.getInstance().apply { timeInMillis = primaryWorkout.startTimeMillis }[Calendar.HOUR_OF_DAY].toFloat()
            } else {
                modalHour
            }
            val angle = 2f * Math.PI.toFloat() * hour / 24f

            val windowStart = snap.dayStartMillis - (28L * dayMillis)
            val freqCount = actualWorkouts.count { it.startTimeMillis in windowStart..snap.dayStartMillis + dayMillis }

            val daysSinceWorkout = if (dayWorkouts.isNotEmpty()) {
                val gap = lastWorkoutDay?.let { (snap.epochDay - it).toFloat() } ?: 1f
                lastWorkoutDay = snap.epochDay
                gap
            } else {
                lastWorkoutDay?.let { (snap.epochDay - it).toFloat() } ?: 7f
            }

            val intensity = if (dayWorkouts.isEmpty()) {
                0f
            } else {
                dayWorkouts.mapNotNull { w ->
                    w.intensityFactor ?: w.averageHeartRate?.let { hr ->
                        hr / (w.estimatedMaxHeartRate?.toFloat() ?: 190f)
                    }
                }.average().toFloat().takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0.5f
            }

            M5_ForecastDay(
                chronotypeSin = sin(angle),
                chronotypeCos = cos(angle),
                historicalFrequency = (freqCount * 7f / 28f).coerceIn(0f, 14f),
                typicalIntensity = intensity,
                restDayProximity = -daysSinceWorkout.coerceIn(0f, 7f),
                chronicLoad = snap.fitness.ctl
            )
        }
    }

    private fun cumulativeTrimp24h(current: WorkoutSession, actualWorkouts: List<WorkoutSession>): Float {
        val start = current.startTimeMillis - 24L * 60L * 60L * 1000L
        return actualWorkouts.filter { it.startTimeMillis in start..current.startTimeMillis }
            .sumOf { (it.trimpScore ?: 0f).toDouble() }.toFloat()
    }

    private fun trainingAgeYears(actualWorkouts: List<WorkoutSession>): Float {
        val first = actualWorkouts.minOfOrNull { it.startTimeMillis } ?: return 0f
        return ((System.currentTimeMillis() - first).toFloat() / (365.25f * 24f * 60f * 60f * 1000f)).coerceIn(0f, 40f)
    }

    private fun recoverySpeed(actualWorkouts: List<WorkoutSession>): Float {
        val recoveryHours = actualWorkouts.mapNotNull { it.estimatedRecoveryHours }.takeLast(28)
        return if (recoveryHours.isEmpty()) 1f else (24f / recoveryHours.average().toFloat().coerceAtLeast(1f)).coerceIn(0.25f, 2f)
    }

    private fun heatTolerance(actualWorkouts: List<WorkoutSession>): Float {
        val warmSessions = actualWorkouts.filter { it.heatIndex != null && it.heartRateDriftPercent != null }.takeLast(28)
        if (warmSessions.isEmpty()) return 0.7f
        val averageDrift = warmSessions.mapNotNull { it.heartRateDriftPercent }.average().toFloat()
        return (1f - averageDrift / 20f).coerceIn(0f, 1f)
    }

    private fun injuryRiskProxy(actualWorkouts: List<WorkoutSession>): Float {
        val recent = actualWorkouts.takeLast(28)
        if (recent.isEmpty()) return 0.3f
        val highLoad = recent.count { (it.trimpScore ?: 0f) > 120f }.toFloat() / recent.size
        val poorRecovery = recent.count { (it.estimatedRecoveryHours ?: 0) > 36 }.toFloat() / recent.size
        return (0.15f + highLoad * 0.45f + poorRecovery * 0.4f).coerceIn(0f, 1f)
    }

    private fun chronotype(actualWorkouts: List<WorkoutSession>): Float {
        val hours = actualWorkouts.takeLast(28).map { session ->
            Calendar.getInstance().apply { timeInMillis = session.startTimeMillis }[Calendar.HOUR_OF_DAY].toFloat()
        }
        return if (hours.isEmpty()) 0.5f else (hours.average().toFloat() / 24f).coerceIn(0f, 1f)
    }
}
