package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Hybrid physiology-first calculation pass.
 *
 * Computes deterministic, physiologically grounded session metrics (sample-integrated
 * Banister TRIMP, HRR-based zones, time-midpoint Pa:HR decoupling, terminal HRR60,
 * submaximal VO2Max, and fitness-aware substrate oxidation) and applies bounded ML
 * refinement via [FitnessPredictionPipeline].
 */
class CalculateAdvancedMetricsUseCase(
    private val pipeline: FitnessPredictionPipeline,
    private val intelligenceEngine: TrainingIntelligenceEngine,
    private val fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
) {

    companion object {
        const val ALGORITHM_VERSION = 1
    }

    constructor(
        ensemble: EnsembleInferenceEngine,
        intelligenceEngine: TrainingIntelligenceEngine,
        fitnessEngine: FitnessTrendEngine = FitnessTrendEngine()
    ) : this(LegacyEnsemblePipeline(ensemble), intelligenceEngine, fitnessEngine)

    fun execute(sessions: List<WorkoutSession>): List<WorkoutSession> {
        val sortedSessions = sessions.sortedBy { it.startTimeMillis }
        if (sortedSessions.isEmpty()) return emptyList()

        val processedSessions = mutableListOf<WorkoutSession>()
        val recentWindow = ArrayDeque<WorkoutSession>(28)

        var ctl42 = 0f
        var ctl28 = 0f
        var atl = 0f
        var lastDay: Long? = null

        val profile = intelligenceEngine.calculatePhysiologyProfile(sortedSessions)

        for ((currentDay, sessionsOnDay) in sortedSessions.groupBy {
            TrainingDataUtils.toLocalEpochDay(it.startTimeMillis)
        }.toSortedMap()) {
            if (lastDay != null && currentDay > lastDay) {
                for (d in (lastDay + 1) until currentDay) {
                    ctl42 += (0f - ctl42) / 42f
                    ctl28 += (0f - ctl28) / 28f
                    atl += (0f - atl) / 7f
                }
            }

            val processedOnDay = ArrayList<WorkoutSession>(sessionsOnDay.size)
            sessionsOnDay.forEach { session ->
                val processed = processHybridSequence(
                    session = session,
                    recent = recentWindow.toList(),
                    profile = profile,
                    currentCtl42 = ctl42,
                    currentCtl28 = ctl28,
                    currentAtl = atl
                )
                processedOnDay += processed
                if (recentWindow.size == 28) recentWindow.removeFirst()
                recentWindow.addLast(processed)
            }

            val dailyLoad = processedOnDay.sumOf { (it.trimpScore ?: 0f).toDouble() }
                .toFloat()
                .coerceIn(0f, 600f)
            ctl42 += (dailyLoad - ctl42) / 42f
            ctl28 += (dailyLoad - ctl28) / 28f
            atl += (dailyLoad - atl) / 7f
            lastDay = currentDay

            processedSessions.addAll(processedOnDay)
        }

        return processedSessions
    }

    private fun processHybridSequence(
        session: WorkoutSession,
        recent: List<WorkoutSession>,
        profile: PhysiologyProfile,
        currentCtl42: Float,
        currentCtl28: Float,
        currentAtl: Float
    ): WorkoutSession {
        val validated = applyRigidQualityGates(session, recent, profile)
        val baseTsb = currentCtl42 - currentAtl
        val acwr = if (currentCtl28 > 1f) (currentAtl / currentCtl28).coerceIn(0f, 5f) else 1.0f

        if (validated.durationSeconds <= 0) {
            val restHr = (validated.restingHeartRate?.toDouble()
                ?: profile.rollingRestingHr.value?.toDouble()
                ?: 60.0).coerceIn(30.0, 110.0)
            val maxHr = (validated.estimatedMaxHeartRate?.toDouble()
                ?: (208.0 - 0.7 * (validated.age ?: 30))).coerceAtLeast(120.0)
            val hrReserve = (maxHr - restHr).coerceAtLeast(50.0)

            val bgTrimp = calculateRobustBackgroundTrimp(
                hrSamples = validated.heartRateSamples,
                stepSamples = validated.stepSamples,
                totalSteps = validated.totalSteps ?: 0,
                avgHr = validated.averageHeartRate?.toDouble(),
                restHr = restHr,
                hrReserve = hrReserve,
                isMale = validated.isMale ?: true
            )

            val hrvRatio = if (validated.isHrvEstimated) 1.0f else calculateHrvRatio(validated, recent, profile)
            val readiness = PredictionMath.computeAlgorithmicReadiness(
                tsb = baseTsb,
                acwr = acwr,
                dailyLoad = bgTrimp,
                remainingRecoveryHours = 0f,
                sleepHours = validated.sleepHours ?: 7.5f,
                deepSleepPct = validated.deepSleepPct ?: 0.25f,
                remSleepPct = validated.remSleepPct ?: 0.20f,
                hrvRatio = hrvRatio
            )

            return validated.copy(
                trimpScore = bgTrimp,
                banisterTrimp = bgTrimp,
                edwardsTrimp = bgTrimp,
                luciaTrimp = bgTrimp,
                tsbScore = baseTsb,
                estimatedRecoveryHours = 0,
                readinessScore = readiness,
                confidenceScore = if (validated.isHrvEstimated) 0.6f else 0.9f
            )
        }

        val baseMetrics = calculateBaseScientificMetrics(validated, recent, profile, currentCtl42)

        val weight = validated.weightKg ?: 70f
        val priorLoad24h = calculateRecentCumulativeTrimp(recent, validated.startTimeMillis)
        val distance = validated.distanceMeters ?: 0f
        val gradePercent = if (distance > 100f) {
            ((validated.elevationGainedMeters ?: 0f) / distance * 100f).coerceIn(-20f, 30f)
        } else 0f

        val hrvRatio = calculateHrvRatio(baseMetrics, recent, profile)
        val speedMps = if (distance > 0f) {
            distance / validated.durationSeconds.toFloat()
        } else 0f
        val avgHr = (baseMetrics.averageHeartRate ?: 120f).coerceAtLeast(40f)

        val predictionInput = SessionPredictionInput(
            baseTrimp = baseMetrics.banisterTrimp ?: 0f,
            prior24hTrimp = priorLoad24h,
            hrvRatio = hrvRatio,
            thermalStress = normalizedThermalStress(validated.heatIndex),
            cardiacDriftPercent = baseMetrics.heartRateDriftPercent ?: 0f,
            intensityRatio = (baseMetrics.intensityFactor ?: 0.5f).coerceIn(0.05f, 0.98f),
            sleepHours = validated.sleepHours ?: 7.5f,
            deepSleepPct = validated.deepSleepPct ?: 0.25f,
            remSleepPct = validated.remSleepPct ?: 0.20f,
            morningHrv = baseMetrics.hrvRmssd ?: 50f,
            restingHrDelta = calculateRhrSpike(baseMetrics, recent, profile),
            tsb = baseTsb,
            speedMpsToHrRatio = if (speedMps > 0f) speedMps / avgHr else 0f,
            mechanicalLoad = baseMetrics.mechanicalLoad ?: 0f,
            gradePercent = gradePercent,
            cadenceConsistency = calculateCadenceConsistency(validated),
            durationSeconds = validated.durationSeconds.toFloat(),
            age = (validated.age ?: 30).toFloat(),
            weightKg = weight,
            isMale = validated.isMale ?: true
        )

        val prediction = pipeline.predictSession(predictionInput)

        val vo2Confidence = baseMetrics.confidenceScore
        val finalVo2 = blendVo2Estimate(
            baseVo2 = baseMetrics.estimatedVo2Max ?: 40f,
            mlVo2 = prediction.vo2EstimateRelative,
            confidence = vo2Confidence
        )

        val baseTrimp = baseMetrics.banisterTrimp ?: 0f
        val finalTrimp = blendTrimpEstimate(
            baseTrimp = baseTrimp,
            mlTrimp = prediction.refinedTrimp
        )

        val baseRecovery = baseMetrics.estimatedRecoveryHours ?: 0
        val finalRecovery = blendRecoveryEstimate(
            baseRecovery = baseRecovery,
            mlRecovery = prediction.recoveryHours,
            profile = profile
        )

        val sessionReadiness = PredictionMath.computeAlgorithmicReadiness(
            tsb = baseTsb,
            acwr = acwr,
            dailyLoad = finalTrimp,
            remainingRecoveryHours = finalRecovery.toFloat(),
            sleepHours = validated.sleepHours ?: 7.5f,
            deepSleepPct = validated.deepSleepPct ?: 0.25f,
            remSleepPct = validated.remSleepPct ?: 0.20f,
            hrvRatio = if (baseMetrics.isHrvEstimated) 1.0f else hrvRatio
        )

        return baseMetrics.copy(
            trimpScore = finalTrimp.coerceAtLeast(0f),
            tsbScore = baseTsb,
            estimatedVo2Max = finalVo2.coerceIn(10f, 90f),
            estimatedRecoveryHours = finalRecovery,
            readinessScore = sessionReadiness,
            confidenceScore = vo2Confidence.coerceIn(0.1f, 1.0f)
        )
    }

    private fun calculateBaseScientificMetrics(
        s: WorkoutSession,
        recent: List<WorkoutSession>,
        profile: PhysiologyProfile,
        currentCtl42: Float
    ): WorkoutSession {
        val avgHr = s.averageHeartRate ?: 120f
        val age = s.age ?: 30
        val weight = (s.weightKg ?: 70f).toDouble().coerceIn(30.0, 200.0)
        val totalDurationSec = s.durationSeconds.coerceAtLeast(60)
        val rawDistance = s.distanceMeters ?: 0f

        val isStepLocomotion = s.workoutType == WorkoutType.WALKING ||
            s.workoutType == WorkoutType.RUNNING ||
            s.workoutType == WorkoutType.TREADMILL ||
            s.workoutType == WorkoutType.HIIT ||
            s.workoutType == WorkoutType.OTHER

        val effectiveSteps: Int? = if (isStepLocomotion) {
            val rawSteps = s.totalSteps ?: s.stepSamples.sumOf { it.steps }.takeIf { it > 0 }
            val isPlausible = if (rawSteps != null && rawSteps > 0) {
                val impliedCadence = rawSteps / (totalDurationSec / 60.0)
                val impliedStride = if (rawDistance > 50f) rawDistance / rawSteps else 1.0f
                impliedCadence in 20.0..250.0 && impliedStride in 0.3..2.8
            } else {
                false
            }

            if (isPlausible) {
                rawSteps
            } else if (s.averageCadence != null && s.averageCadence > 20f && s.averageCadence < 250f) {
                (s.averageCadence * (totalDurationSec / 60.0)).toInt()
            } else if (rawDistance > 10f) {
                val heightM = (s.heightCm ?: 175f) / 100f
                val estimatedStride = when (s.workoutType) {
                    WorkoutType.RUNNING, WorkoutType.TREADMILL -> heightM * 0.72f
                    WorkoutType.WALKING -> heightM * 0.415f
                    else -> heightM * 0.55f
                }.coerceIn(0.5f, 2.0f)
                (rawDistance / estimatedStride).toInt().coerceAtLeast(1)
            } else if (totalDurationSec >= 30) {
                val stdCadence = when (s.workoutType) {
                    WorkoutType.RUNNING, WorkoutType.TREADMILL -> 155.0
                    WorkoutType.WALKING -> 110.0
                    else -> 125.0
                }
                (stdCadence * (totalDurationSec / 60.0)).toInt().coerceAtLeast(1)
            } else {
                rawSteps
            }
        } else {
            null
        }

        val totalStepsForCalc = effectiveSteps ?: 0

        val impliedStride = if (totalStepsForCalc > 0) rawDistance / totalStepsForCalc else 0f
        val isStrideUnrealistic = isStepLocomotion && totalStepsForCalc > 0 && (rawDistance <= 10f || impliedStride < 0.30f || impliedStride > 2.8f)

        val totalDistance = if (isStrideUnrealistic) {
            val heightM = (s.heightCm ?: 175f) / 100f
            val strideFactor = when (s.workoutType) {
                WorkoutType.RUNNING, WorkoutType.TREADMILL -> 0.72f
                WorkoutType.WALKING -> 0.415f
                else -> 0.55f
            }
            val estimatedStride = (heightM * strideFactor).coerceIn(0.4f, 2.0f)
            totalStepsForCalc * estimatedStride
        } else {
            rawDistance
        }

        // Stable physiological resting & max HR baselines (never lower maxHR on an easy workout).
        val restHr = s.restingHeartRate?.toDouble()?.coerceIn(30.0, 110.0)
            ?: profile.rollingRestingHr.value?.toDouble()?.coerceIn(30.0, 110.0)
            ?: 60.0

        val agePredictedMaxHr = 208.0 - (0.7 * age)
        val baseEstimatedMax = s.estimatedMaxHeartRate?.toDouble()?.takeIf { it > 110.0 } ?: agePredictedMaxHr
        val sustainedObservedMax = findSustainedPeakHr(s.heartRateSamples, agePredictedMaxHr * 0.90)
        val maxHr = maxOf(baseEstimatedMax, sustainedObservedMax ?: 0.0).coerceIn(120.0, 225.0)
        val heartRateReserve = (maxHr - restHr).coerceAtLeast(50.0)

        val speedMps = if (totalDurationSec > 0) totalDistance / totalDurationSec.toFloat() else 0f
        val speedMpm = speedMps * 60.0
        val cadence = if (totalDurationSec > 10 && totalStepsForCalc > 0) {
            totalStepsForCalc / (totalDurationSec / 60.0)
        } else {
            (s.averageCadence ?: 0f).toDouble()
        }
        val strideLength = if (totalStepsForCalc > 0 && totalDistance > 0f) {
            totalDistance / totalStepsForCalc
        } else {
            s.averageStrideLengthMeters ?: 0f
        }
        val averagePaceMinPerKm = if (speedMps > 0f) (1000.0 / speedMps / 60.0).toFloat() else 0f
        val isRunning = s.workoutType == WorkoutType.RUNNING || s.workoutType == WorkoutType.TREADMILL
        val isCycling = s.workoutType == WorkoutType.CYCLING

        val zones = calculateHrZones(s.heartRateSamples, maxHr, restHr, totalDurationSec)

        // Sample-integrated Banister TRIMP when HR time-series is present; fallback to avgHR.
        val intensityHrr = ((avgHr - restHr) / heartRateReserve).coerceIn(0.05, 0.98)
        val sexFactor = if (s.isMale == true) 0.64 else 0.86
        val exponentFactor = if (s.isMale == true) 1.92 else 1.67

        val rawBanister = calculateSampleIntegratedBanisterTrimp(
            samples = s.heartRateSamples,
            totalDurationSec = totalDurationSec,
            restHr = restHr,
            heartRateReserve = heartRateReserve,
            sexFactor = sexFactor,
            exponentFactor = exponentFactor,
            fallbackIntensityHrr = intensityHrr
        )
        val banisterTrimp = rawBanister.coerceAtMost(600.0)

        val edwardsTrimp =
            (zones.zone1RecoverySec / 60.0 * 1) +
                (zones.zone2AerobicSec / 60.0 * 2) +
                (zones.zone3TempoSec / 60.0 * 3) +
                (zones.zone4ThresholdSec / 60.0 * 4) +
                (zones.zone5AnaerobicSec / 60.0 * 5)

        val luciaTrimp =
            (zones.zone1RecoverySec / 60.0 * 1) +
                ((zones.zone2AerobicSec + zones.zone3TempoSec) / 60.0 * 2) +
                ((zones.zone4ThresholdSec + zones.zone5AnaerobicSec) / 60.0 * 3)

        // VO2 max models.
        val uthVo2 = (15.3 * (maxHr / restHr)).coerceIn(15.0, 95.0)
        val gradeFraction = if (totalDistance > 100f) {
            ((s.elevationGainedMeters ?: 0f) / totalDistance).toDouble().coerceIn(-0.15, 0.25)
        } else 0.0

        val cooperVo2: Double? = if (isRunning && intensityHrr >= 0.85 && totalDurationSec in 720..5400 && totalDistance > 0f) {
            val equivalent12MinDistance = totalDistance * (720.0 / totalDurationSec).pow(0.94)
            ((equivalent12MinDistance - 504.9) / 44.73).coerceIn(15.0, 95.0)
        } else {
            null
        }

        val metabolicDemand = when {
            isRunning -> 3.5 + 0.2 * speedMpm + 0.9 * speedMpm * gradeFraction
            isCycling && (s.averagePowerWatts ?: 0f) > 20f ->
                7.0 + (10.8 * (s.averagePowerWatts ?: 0f) / weight)
            else -> 3.5 + 0.1 * speedMpm + 1.8 * speedMpm * gradeFraction
        }
        val acsmVo2 = metabolicDemand.coerceIn(5.0, 110.0)

        val hasValidSubmaxSpeed = (!isCycling && speedMpm > 40.0) || (isCycling && (s.averagePowerWatts ?: 0f) > 20f)
        val friendVo2 = if (hasValidSubmaxSpeed && totalDurationSec >= 600 && avgHr >= restHr + 25 && intensityHrr >= 0.45) {
            (3.5 + (metabolicDemand - 3.5) / intensityHrr).coerceIn(15.0, 90.0)
        } else {
            null
        }

        val rawFinalVo2Max: Double = when {
            cooperVo2 != null && friendVo2 != null ->
                (cooperVo2 * 0.30 + friendVo2 * 0.55 + uthVo2 * 0.15)
            cooperVo2 != null ->
                (cooperVo2 * 0.65 + uthVo2 * 0.35)
            friendVo2 != null ->
                (friendVo2 * 0.75 + uthVo2 * 0.25)
            else -> uthVo2
        }.coerceIn(15.0, 90.0)

        // Mechanical load and locomotion stress.
        val mechanicalLoad = (totalDistance / 1000f) * (0.6f + intensityHrr.toFloat().pow(1.35f) * 1.8f)
        val locomotionStress = (totalStepsForCalc / 1000f) * (if (cadence > 0) (cadence / 160f).toFloat() else 1f)
        val mechanicalDensity = (mechanicalLoad / (totalDurationSec / 60f)).coerceIn(0f, 10f)

        // Terminal post-exercise HRR60 and time-midpoint Pa:HR decoupling.
        val hrRecovery = calculateHeartRateRecovery(s)
        val decoupling = calculateAerobicDecoupling(s)

        val driftSeverity = when {
            decoupling < 3.0 -> "Excellent"
            decoupling < 5.0 -> "Good"
            decoupling < 8.0 -> "Moderate"
            else -> "Poor"
        }

        val estimatedRpe = (intensityHrr * 10.0 + (decoupling.coerceAtLeast(0.0) * 0.08) +
            (zones.zone5AnaerobicSec / 60.0) * 0.4).coerceIn(1.0, 10.0)

        val aerobicEfficiencyValue = if (speedMpm > 40.0 && avgHr > restHr + 15) {
            val rawEf = (speedMpm / avgHr).toFloat()
            if (isRunning) rawEf else rawEf * 1.4f
        } else {
            0f
        }

        // Confidence and EMA smoothing anchored to the session's own timestamp.
        val vo2Confidence = ((totalDurationSec / 1800f).coerceIn(0f, 0.5f) +
            (if (decoupling < 5.0) 0.3f else 0.1f) +
            (intensityHrr.toFloat() * 0.2f)).coerceIn(0.1f, 1.0f)

        val decayedBaseline = fitnessEngine.getDecayedVo2Max(recent, atTimestamp = s.startTimeMillis)
        val prevEma = if (decayedBaseline > 0f) {
            decayedBaseline
        } else {
            recent.lastOrNull { (it.estimatedVo2Max ?: 0f) > 0f }?.estimatedVo2Max ?: rawFinalVo2Max.toFloat()
        }

        val finalVo2Max = if (friendVo2 != null || cooperVo2 != null) {
            (rawFinalVo2Max.toFloat() * vo2Confidence) + (prevEma * (1f - vo2Confidence))
        } else {
            // Low-confidence / indoor / non-GPS workouts shouldn't overwrite an established VO2Max baseline.
            if (decayedBaseline > 0f) decayedBaseline else rawFinalVo2Max.toFloat()
        }

        // Recovery estimation.
        val hrrScore = hrRecovery?.toDouble() ?: 20.0
        val recoveryLoad =
            (banisterTrimp * 0.65) +
                (edwardsTrimp * 0.20) +
                (luciaTrimp * 0.15) +
                ((zones.zone5AnaerobicSec / 60.0) * 1.5)

        val recoveryModifier = when {
            hrrScore >= 35 -> 0.8
            hrrScore >= 25 -> 1.0
            else -> 1.25
        }

        val oneDayAgo = s.startTimeMillis - 86_400_000L
        val recentLoad = recent.filter { it.startTimeMillis >= oneDayAgo }
            .sumOf { (it.trimpScore ?: 0f).toDouble() }

        val densityFactor = when {
            recentLoad < 50 -> 0.95
            recentLoad < 100 -> 1.00
            recentLoad < 150 -> 1.05
            else -> 1.10
        }

        val shouldEstimateRecovery = totalDurationSec >= 600 && (banisterTrimp >= 8.0 || avgHr >= restHr + 20)
        val normalizedLoad = recoveryLoad.pow(1.04)

        val estimatedRecoveryHours = if (shouldEstimateRecovery) {
            ((normalizedLoad / 16.5) + (decoupling.coerceAtLeast(0.0) * 0.15) + (intensityHrr * 3.0))
                .times(recoveryModifier * densityFactor)
                .toInt()
                .coerceIn(1, 96)
        } else {
            null
        }

        val hrvValue = s.hrvRmssd ?: (135f - restHr.toFloat() - (age / 2f)).coerceIn(15f, 110f)

        // Fitness-aware metabolic fueling: higher chronic fitness shifts the fat-to-carb crossover slightly upward.
        val totalCalories = s.caloriesKcal ?: (banisterTrimp * 7.5).toFloat()
        val fitnessCrossoverShift = (currentCtl42 / 120.0).coerceIn(0.0, 0.12)
        val effectiveIntensityForRer = (intensityHrr - fitnessCrossoverShift).coerceIn(0.0, 1.0)
        val rer = (0.70 + (effectiveIntensityForRer * 0.35)).coerceIn(0.70, 1.00)
        val carbPct = ((rer - 0.70) / 0.30).coerceIn(0.0, 1.0)
        val fatPct = 1.0 - carbPct

        val fatGrams = (totalCalories * fatPct / 9.0).toFloat()
        val carbGrams = (totalCalories * carbPct / 4.0).toFloat()

        return s.copy(
            totalSteps = effectiveSteps,
            distanceMeters = totalDistance,
            estimatedVo2Max = finalVo2Max,
            uthVo2Max = uthVo2.toFloat(),
            cooperVo2Max = cooperVo2?.toFloat(),
            acsmVo2Max = acsmVo2.toFloat(),
            friendVo2Max = friendVo2?.toFloat(),
            banisterTrimp = banisterTrimp.toFloat(),
            edwardsTrimp = edwardsTrimp.toFloat(),
            luciaTrimp = luciaTrimp.toFloat(),
            trimpScore = banisterTrimp.toFloat(),
            strainScore = (banisterTrimp / 10.0).toFloat(),
            intensityFactor = intensityHrr.toFloat(),
            estimatedRecoveryHours = estimatedRecoveryHours,
            heartRateRecovery = hrRecovery,
            hrvRmssd = hrvValue,
            isHrvEstimated = s.isHrvEstimated,
            readinessScore = calculateReadiness(banisterTrimp, restHr, hrRecovery),
            estimatedRpe = estimatedRpe.toFloat(),
            aerobicEfficiency = aerobicEfficiencyValue,
            efficiencyFactor = aerobicEfficiencyValue,
            mechanicalLoad = mechanicalLoad,
            locomotionStress = locomotionStress,
            mechanicalDensity = mechanicalDensity,
            heartRateDriftPercent = decoupling.toFloat(),
            heartRateDriftSeverity = driftSeverity,
            confidenceScore = vo2Confidence,
            hrZoneDistribution = zones,
            aerobicLoad = (zones.zone2AerobicSec + zones.zone3TempoSec) / 60f,
            anaerobicLoad = (zones.zone4ThresholdSec + (zones.zone5AnaerobicSec * 1.5f)) / 60f,
            trainingEffectLabel = determineTrainingEffect(banisterTrimp, totalDurationSec),
            averageCadence = cadence.toFloat(),
            averageStrideLengthMeters = strideLength,
            averagePaceMinPerKm = averagePaceMinPerKm,
            cadenceConsistency = calculateCadenceConsistency(s),
            estimatedCarbsGrams = carbGrams,
            estimatedFatGrams = fatGrams,
            metabolicEfficiency = (fatPct * 100).toFloat()
        )
    }

    private fun findSustainedPeakHr(samples: List<HeartRateSample>, minThreshold: Double): Double? {
        val highSamples = samples.filter { it.bpm.toDouble() in minThreshold..225.0 }
        if (highSamples.size < 3) return null
        val sortedDesc = highSamples.map { it.bpm.toDouble() }.sortedDescending()
        // Take the 3rd highest sample so a single optical sensor glitch cannot spike maxHR.
        return sortedDesc.getOrNull(2)
    }

    private fun calculateSampleIntegratedBanisterTrimp(
        samples: List<HeartRateSample>,
        totalDurationSec: Long,
        restHr: Double,
        heartRateReserve: Double,
        sexFactor: Double,
        exponentFactor: Double,
        fallbackIntensityHrr: Double
    ): Double {
        if (samples.size < 5) {
            return (totalDurationSec / 60.0) * fallbackIntensityHrr * sexFactor * exp(exponentFactor * fallbackIntensityHrr)
        }
        val sorted = samples.sortedBy { it.timestampMillis }
        var integratedTrimp = 0.0
        var coveredSec = 0.0

        sorted.zipWithNext { cur, next ->
            val dtSec = ((next.timestampMillis - cur.timestampMillis) / 1000.0).coerceIn(0.0, 60.0)
            if (dtSec > 0.0) {
                val midHr = (cur.bpm + next.bpm) / 2.0
                val hrr = ((midHr - restHr) / heartRateReserve).coerceIn(0.0, 1.0)
                integratedTrimp += (dtSec / 60.0) * hrr * sexFactor * exp(exponentFactor * hrr)
                coveredSec += dtSec
            }
        }

        if (coveredSec < 30.0) {
            return (totalDurationSec / 60.0) * fallbackIntensityHrr * sexFactor * exp(exponentFactor * fallbackIntensityHrr)
        }
        val coverageScale = (totalDurationSec.toDouble() / coveredSec).coerceIn(1.0, 2.0)
        return integratedTrimp * coverageScale
    }

    private fun calculateAerobicDecoupling(s: WorkoutSession): Double {
        val samples = s.heartRateSamples.sortedBy { it.timestampMillis }
        if (samples.size < 6) return 0.0

        val startTs = s.startTimeMillis
        val endTs = s.endTimeMillis.takeIf { it > startTs } ?: samples.last().timestampMillis
        val midTs = startTs + (endTs - startTs) / 2L

        val firstHalfHr = samples.filter { it.timestampMillis <= midTs }.map { it.bpm }.average()
        val secondHalfHr = samples.filter { it.timestampMillis > midTs }.map { it.bpm }.average()
        if (firstHalfHr.isNaN() || secondHalfHr.isNaN() || firstHalfHr <= 0.0 || secondHalfHr <= 0.0) {
            return 0.0
        }

        // Prefer true Pa:HR aerobic decoupling when pace samples exist in both halves.
        val paceSamples = s.paceSamples.filter { it.paceMinPerKm > 0f }
        if (paceSamples.size >= 4) {
            val p1 = paceSamples.filter { it.timestampMillis <= midTs }
            val p2 = paceSamples.filter { it.timestampMillis > midTs }
            if (p1.size >= 2 && p2.size >= 2) {
                val speed1 = p1.map { 1000.0 / it.paceMinPerKm }.average()
                val speed2 = p2.map { 1000.0 / it.paceMinPerKm }.average()
                val ef1 = speed1 / firstHalfHr
                val ef2 = speed2 / secondHalfHr
                if (ef1 > 0.0) {
                    return ((ef1 - ef2) / ef1 * 100.0).coerceIn(-50.0, 50.0)
                }
            }
        }

        return calculateHrDrift(firstHalfHr, secondHalfHr) ?: 0.0
    }

    private fun calculateRecentCumulativeTrimp(
        recent: List<WorkoutSession>,
        currentStartTimeMillis: Long
    ): Float {
        val oneDayAgo = currentStartTimeMillis - 86_400_000L
        return recent.filter { TrainingDataUtils.isActualWorkout(it) && it.startTimeMillis >= oneDayAgo }
            .sumOf { (it.trimpScore ?: 0f).toDouble() }
            .toFloat()
    }

    private fun blendVo2Estimate(baseVo2: Float, mlVo2: Float, confidence: Float): Float {
        if (mlVo2 !in 10f..90f) return baseVo2
        val mlWeight = (confidence * 0.35f).coerceIn(0.10f, 0.35f)
        return (baseVo2 * (1f - mlWeight)) + (mlVo2 * mlWeight)
    }

    private fun blendTrimpEstimate(baseTrimp: Float, mlTrimp: Float): Float {
        if (!mlTrimp.isFinite() || mlTrimp <= 0f || baseTrimp <= 0f) return baseTrimp
        val boundedMl = mlTrimp.coerceIn(baseTrimp * 0.60f, baseTrimp * 1.40f)
        return (baseTrimp * 0.80f) + (boundedMl * 0.20f)
    }

    private fun blendRecoveryEstimate(
        baseRecovery: Int,
        mlRecovery: Float,
        profile: PhysiologyProfile
    ): Int {
        if (baseRecovery <= 0) return 0
        if (!mlRecovery.isFinite() || mlRecovery <= 0f) return baseRecovery
        val boundedMl = mlRecovery.toInt().coerceIn(1, 120)
        val profileVelocity = when {
            profile.consistencyStreakDays > 14 -> 0.85f
            profile.consistencyStreakDays > 7 -> 0.95f
            else -> 1.0f
        }

        val blended = ((baseRecovery * 0.70f) + (boundedMl * 0.30f)) * profileVelocity
        return blended.toInt().coerceIn(1, 120)
    }

    private fun calculateHrvRatio(
        s: WorkoutSession,
        recent: List<WorkoutSession>,
        profile: PhysiologyProfile
    ): Float {
        val recentHrv = recent
            .filter { !it.isHrvEstimated }
            .mapNotNull { it.hrvRmssd?.takeIf { v -> !v.isNaN() && v > 0f } }
        val baseline = recentHrv.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: profile.hrvBaseline.value
            ?: 50f
        return ((s.hrvRmssd ?: baseline) / baseline.coerceAtLeast(1f)).coerceIn(0.25f, 2f)
    }

    private fun normalizedThermalStress(heatIndexCelsius: Float?): Float {
        return (((heatIndexCelsius ?: 15f) - 15f) / 20f).coerceIn(0f, 1f)
    }

    private fun calculateRhrSpike(
        s: WorkoutSession,
        recent: List<WorkoutSession>,
        profile: PhysiologyProfile
    ): Float {
        val recentRhr = recent
            .filter { !it.isRestingHrEstimated }
            .mapNotNull { it.restingHeartRate }
        val baseline = recentRhr.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: profile.rollingRestingHr.value
            ?: 60f
        return ((s.restingHeartRate?.toFloat() ?: baseline) - baseline).coerceIn(-15f, 25f)
    }

    private fun applyRigidQualityGates(
        session: WorkoutSession,
        recent: List<WorkoutSession>,
        profile: PhysiologyProfile
    ): WorkoutSession {
        val gatedAvgHr = session.averageHeartRate?.coerceIn(35f, 230f)
        val gatedPeakHr = session.peakHeartRate?.coerceIn(35, 230)
        val gatedDuration = session.durationSeconds.coerceIn(0, 480 * 60)

        val recentSleep = recent
            .filter { !TrainingDataUtils.isSyntheticRestDay(it) }
            .mapNotNull { it.sleepHours?.takeIf { v -> !v.isNaN() && v > 0f } }
        val gatedSleep = session.sleepHours?.coerceIn(0f, 24f)
            ?: recentSleep.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: 7.5f
        val gatedDeepSleep = session.deepSleepPct?.coerceIn(0.02f, 0.7f) ?: 0.25f
        val gatedRemSleep = session.remSleepPct?.coerceIn(0.02f, 0.7f) ?: 0.20f

        val isHrvMissing = session.hrvRmssd == null || session.hrvRmssd.isNaN() || session.hrvRmssd <= 0f
        val recentHrv = recent
            .filter { !it.isHrvEstimated }
            .mapNotNull { it.hrvRmssd?.takeIf { v -> !v.isNaN() && v > 0f } }
        val restHr = session.restingHeartRate ?: profile.rollingRestingHr.value?.toInt() ?: 60
        val age = session.age ?: 30
        val estimatedHrv = recentHrv.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: profile.hrvBaseline.value
            ?: (135f - restHr.toFloat() - (age / 2f)).coerceIn(15f, 110f)
        val gatedHrv = if (isHrvMissing) estimatedHrv else session.hrvRmssd

        return session.copy(
            averageHeartRate = gatedAvgHr,
            peakHeartRate = gatedPeakHr,
            durationSeconds = gatedDuration,
            sleepHours = gatedSleep,
            deepSleepPct = gatedDeepSleep,
            remSleepPct = gatedRemSleep,
            hrvRmssd = gatedHrv,
            isHrvEstimated = isHrvMissing || session.isHrvEstimated
        )
    }

    private fun calculateHeartRateRecovery(s: WorkoutSession): Int? {
        val samples = s.heartRateSamples.sortedBy { it.timestampMillis }
        if (samples.size < 5) return null

        val lastTs = samples.last().timestampMillis
        val firstTs = samples.first().timestampMillis
        val terminalWindowStart = maxOf(
            lastTs - 180_000L,
            firstTs + ((lastTs - firstTs) * 0.80).toLong()
        )
        val terminalSamples = samples.filter { it.timestampMillis >= terminalWindowStart }
        if (terminalSamples.size < 2) return null
        val peakSample = terminalSamples.maxByOrNull { it.bpm } ?: return null

        val targetTimestamp = peakSample.timestampMillis + 60_000L
        val exactRecoverySample = samples.firstOrNull { it.timestampMillis >= targetTimestamp }
        if (exactRecoverySample != null) {
            return (peakSample.bpm - exactRecoverySample.bpm).coerceAtLeast(0)
        }

        val lastSample = samples.last()
        val timeSincePeak = lastSample.timestampMillis - peakSample.timestampMillis
        if (timeSincePeak >= 45_000L) {
            val drop = (peakSample.bpm - lastSample.bpm).coerceAtLeast(0)
            return (drop * (60_000.0 / timeSincePeak)).roundToInt()
        }

        return null
    }

    private fun calculateHrZones(
        samples: List<HeartRateSample>,
        maxHr: Double,
        restHr: Double,
        totalSec: Long
    ): HrZoneDistribution {
        val sorted = samples.sortedBy { it.timestampMillis }
        if (sorted.isEmpty()) return HrZoneDistribution()

        val hrr = (maxHr - restHr).coerceAtLeast(50.0)
        val zones = IntArray(6)

        sorted.zipWithNext { current, next ->
            val durationSec = ((next.timestampMillis - current.timestampMillis) / 1000).coerceIn(0, 60).toInt()
            if (durationSec > 0) {
                val intensity = ((((current.bpm + next.bpm) / 2.0) - restHr) / hrr).coerceIn(0.0, 1.0)
                val detectedZone = when {
                    intensity < 0.56 -> 1
                    intensity < 0.68 -> 2
                    intensity < 0.78 -> 3
                    intensity < 0.90 -> 4
                    else -> 5
                }
                zones[detectedZone] += durationSec
            }
        }

        val coveredSec = zones.sum()
        if (coveredSec > 0 && coveredSec < totalSec * 0.9) {
            val scale = totalSec.toDouble() / coveredSec
            for (z in 1..5) {
                zones[z] = (zones[z] * scale).roundToInt()
            }
        }

        val isLikelyWalking = totalSec < 720 && sorted.maxOf { it.bpm } < 125
        if (isLikelyWalking && (zones[4] + zones[5]) > totalSec * 0.1) {
            zones[2] += zones[4] / 2
            zones[3] += zones[5] / 2
            zones[4] = 0
            zones[5] = 0
        }

        return HrZoneDistribution(zones[1], zones[2], zones[3], zones[4], zones[5])
    }

    private fun calculateHrDrift(firstHalfHr: Double, secondHalfHr: Double): Double? {
        if (firstHalfHr <= 0 || secondHalfHr <= 0) return null
        return ((secondHalfHr - firstHalfHr) / firstHalfHr * 100.0).coerceIn(-50.0, 50.0)
    }

    private fun calculateReadiness(trimp: Double, restHr: Double, hrr: Int?): Float {
        val hrFactor = (60.0 / restHr).coerceIn(0.5, 1.5)
        val loadFactor = (1.0 - (trimp / 450.0)).coerceIn(0.0, 1.0)
        val recoveryFactor = when {
            hrr == null -> 0.9
            hrr >= 35 -> 1.15
            hrr >= 25 -> 1.0
            hrr >= 15 -> 0.85
            else -> 0.7
        }
        return (hrFactor * loadFactor * recoveryFactor * 100.0).toFloat().coerceIn(0f, 100f)
    }

    private fun calculateRobustBackgroundTrimp(
        hrSamples: List<HeartRateSample>,
        stepSamples: List<StepSample>,
        totalSteps: Int,
        avgHr: Double?,
        restHr: Double,
        hrReserve: Double,
        isMale: Boolean
    ): Float {
        if (stepSamples.isNotEmpty() && hrSamples.isNotEmpty()) {
            var activeMovementTrimp = 0.0
            var matchedMovementSteps = 0

            for ((timestampMillis, steps) in stepSamples) {
                val matchingHr = hrSamples.filter {
                    kotlin.math.abs(it.timestampMillis - timestampMillis) <= 180_000L
                }.map { it.bpm }.average()

                if (!matchingHr.isNaN() && steps > 0) {
                    val hrReactivity = ((matchingHr - restHr) / hrReserve).coerceIn(0.0, 1.0)
                    val reactivityFactor = (1.0 + (hrReactivity * 1.5)).coerceIn(0.8, 2.5)
                    val segmentTrimp = (steps / 1000.0 * 1.2) * reactivityFactor
                    activeMovementTrimp += segmentTrimp
                    matchedMovementSteps += steps
                }
            }

            val remainingSteps = (totalSteps - matchedMovementSteps).coerceAtLeast(0)
            val unmappedStepTrimp = (remainingSteps / 1000.0 * 1.2)

            val sedentaryIntensity = if (avgHr != null && avgHr > restHr) {
                ((avgHr - restHr) / hrReserve).coerceIn(0.01, 0.40)
            } else 0.05
            val sexFactor = if (isMale) 0.64 else 0.86
            val expFactor = if (isMale) 1.92 else 1.67
            val sedentaryTrimp = 8.0 * 60.0 * sedentaryIntensity * sexFactor * exp(expFactor * sedentaryIntensity)

            return (activeMovementTrimp + unmappedStepTrimp + sedentaryTrimp).toFloat().coerceIn(0f, 35f)
        } else if (avgHr != null && avgHr > restHr) {
            val intensityHrr = ((avgHr - restHr) / hrReserve).coerceIn(0.01, 0.50)
            val sexFactor = if (isMale) 0.64 else 0.86
            val expFactor = if (isMale) 1.92 else 1.67
            return (12.0 * 60.0 * intensityHrr * sexFactor * exp(expFactor * intensityHrr)).toFloat().coerceIn(0f, 35f)
        } else {
            return (totalSteps / 1000f * 1.2f).coerceIn(0f, 25f)
        }
    }

    private fun calculateCadenceConsistency(session: WorkoutSession): Float {
        val hasDistance = (session.distanceMeters ?: 0f) > 0f
        val hasSteps = (session.totalSteps ?: 0) > 0
        return when {
            hasDistance && hasSteps -> 0.85f
            hasDistance || hasSteps -> 0.80f
            else -> 0.75f
        }
    }

    private fun determineTrainingEffect(trimp: Double, durationSec: Long): String {
        val durationHours = (durationSec / 3600.0).coerceAtLeast(0.33)
        val compositeLoad = (trimp * 0.65) + ((trimp / durationHours) * 0.35)
        return when {
            compositeLoad < 25 -> "Recovery"
            compositeLoad < 55 -> "Aerobic Base"
            compositeLoad < 95 -> "Tempo"
            compositeLoad < 140 -> "Threshold"
            else -> "VO2 Max"
        }
    }
}
