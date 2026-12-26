package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.model.DataConfidence
import com.jay.fitnessanctuary.domain.model.FitnessMetrics
import com.jay.fitnessanctuary.domain.model.HeartRateSample
import com.jay.fitnessanctuary.domain.model.LoadMetrics
import com.jay.fitnessanctuary.domain.model.M4_RiskDay
import com.jay.fitnessanctuary.domain.model.PaceSample
import com.jay.fitnessanctuary.domain.model.PlannedWorkout
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.domain.model.WorkoutType
import com.jay.fitnessanctuary.domain.physiology.load.BanisterTrimpCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class DomainFormulasTest {

    private val fakePipeline = object : FitnessPredictionPipeline {
        override fun predictSession(input: SessionPredictionInput): SessionPredictionResult {
            return SessionPredictionResult(
                refinedTrimp = input.baseTrimp,
                vo2EstimateRelative = 0f,
                recoveryHours = 0f
            )
        }

        override fun predictTrends(input: TrendPredictionInput): TrendPredictionResult {
            return TrendPredictionResult(
                trimpRefined = input.latestSession.trimpScore ?: 0f,
                vo2Refined = input.latestSession.estimatedVo2Max ?: 45f,
                recoveryHours = input.latestSession.estimatedRecoveryHours?.toFloat() ?: 0f,
                riskProbability = 0.1f,
                forecastTrimp3d = floatArrayOf(80f, 80f, 80f),
                readinessScore = input.baseAlgorithmicReadiness
            )
        }

        override fun predictRiskFromSequence(rawSequence: List<M4_RiskDay>): Float = 0.1f

        override fun close() = Unit
    }

    @Test
    fun localEpochDay_keepsEveningAndMorningInDistinctLocalDays() {
        val zone = ZoneId.of("Asia/Kolkata") // UTC+05:30
        val lateNightIst = ZonedDateTime.of(2026, 12, 14, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        val earlyMorningNextIst = ZonedDateTime.of(2026, 12, 15, 1, 0, 0, 0, zone).toInstant().toEpochMilli()

        val day1 = TrainingDataUtils.toLocalEpochDay(lateNightIst, zone)
        val day2 = TrainingDataUtils.toLocalEpochDay(earlyMorningNextIst, zone)

        assertEquals(day1 + 1, day2)
    }

    @Test
    fun unsupportedLegacyMetrics_areNotEmittedAsPhysiology() {
        val calc = CalculateAdvancedMetricsUseCase(fakePipeline, TrainingIntelligenceEngine())
        val baseTs = 1_700_000_000_000L
        val easyRun = WorkoutSession(
            sessionId = "easy_1",
            startTimeMillis = baseTs,
            endTimeMillis = baseTs + 1_800_000L,
            durationSeconds = 1800,
            workoutType = WorkoutType.RUNNING,
            age = 30,
            restingHeartRate = 60,
            estimatedMaxHeartRate = 187,
            averageHeartRate = 125f,
            peakHeartRate = 135,
            distanceMeters = 4000f,
            isMale = true
        )

        val result = calc.execute(listOf(easyRun)).single()
        assertNull(result.estimatedVo2Max)
        assertNull(result.estimatedRecoveryHours)
        assertNull(result.readinessScore)
        assertNull(result.intensityFactor)
    }

    @Test
    fun sampleIntegratedTrimp_exceedsAverageHrTrimpOnIntervals() {
        val start = 1_700_000_000_000L
        val samples = listOf(115, 115, 180, 180, 115, 115, 180, 180, 115).mapIndexed { i, bpm ->
            HeartRateSample(start + i * 10_000L, bpm)
        }
        val result = BanisterTrimpCalculator.calculate(samples, 80, 60.0, 190.0, true, start, start + 80_000L)
        val avgHrr = (((samples.map { it.bpm }.average()) - 60.0) / (190.0 - 60.0)).coerceIn(0.0, 1.0)
        val averageFormula = 80.0 / 60.0 * avgHrr * 0.64 * kotlin.math.exp(1.92 * avgHrr)
        assertNotNull(result)
        assertTrue("Interval-integrated TRIMP should reflect changing interval intensity", result!! > averageFormula)
    }

    @Test
    fun hrZones_areNotEmittedWithoutAnApplicableZoneModel() {
        val calc = CalculateAdvancedMetricsUseCase(fakePipeline, TrainingIntelligenceEngine())
        val start = 1_700_000_000_000L
        // 30-second sampling for 10 minutes (21 samples) at steady 150 bpm
        val samples = (0..20).map { idx -> HeartRateSample(start + idx * 30_000L, 150) }
        val session = WorkoutSession(
            sessionId = "sparse_hr",
            startTimeMillis = start,
            endTimeMillis = start + 600_000L,
            durationSeconds = 600,
            workoutType = WorkoutType.RUNNING,
            age = 30,
            restingHeartRate = 60,
            estimatedMaxHeartRate = 190,
            averageHeartRate = 150f,
            heartRateSamples = samples
        )

        val result = calc.execute(listOf(session)).single()
        assertNull(result.hrZoneDistribution)
    }

    @Test
    fun aerobicDrift_isUnavailableUntilMatchedSegmentCalculatorIsEnabled() {
        val calc = CalculateAdvancedMetricsUseCase(fakePipeline, TrainingIntelligenceEngine())
        val start = 1_700_000_000_000L
        // First half: 6:00/km at 140 bpm (EF = 166.7/140 = 1.19)
        // Second half: 4:30/km at 155 bpm (EF = 222.2/155 = 1.43) -> efficiency improved, decoupling < 0!
        val hrSamples = (0..19).map { i ->
            HeartRateSample(start + i * 60_000L, if (i < 10) 140 else 155)
        }
        val paceSamples = (0..19).map { i ->
            PaceSample(start + i * 60_000L, if (i < 10) 6.0f else 4.5f)
        }
        val session = WorkoutSession(
            sessionId = "neg_split",
            startTimeMillis = start,
            endTimeMillis = start + 1_200_000L,
            durationSeconds = 1200,
            workoutType = WorkoutType.RUNNING,
            restingHeartRate = 60,
            estimatedMaxHeartRate = 190,
            averageHeartRate = 147.5f,
            distanceMeters = 4000f,
            heartRateSamples = hrSamples,
            paceSamples = paceSamples
        )

        val result = calc.execute(listOf(session)).single()
        assertNull(result.heartRateDriftPercent)
        assertNull(result.heartRateDriftSeverity)
    }

    @Test
    fun hrr60_isUnavailableWithoutAStandardizedRecoveryProtocol() {
        val calc = CalculateAdvancedMetricsUseCase(fakePipeline, TrainingIntelligenceEngine())
        val start = 1_700_000_000_000L
        // Mid-workout sprint peak at t=3 min (190 -> 130 drop=60), terminal cooldown peak at t=9 min (170 -> 145 drop=25)
        val samples = listOf(
            HeartRateSample(start + 60_000L, 140),
            HeartRateSample(start + 180_000L, 190),
            HeartRateSample(start + 240_000L, 130),
            HeartRateSample(start + 480_000L, 165),
            HeartRateSample(start + 540_000L, 170),
            HeartRateSample(start + 600_000L, 145)
        )
        val session = WorkoutSession(
            sessionId = "hrr_test",
            startTimeMillis = start,
            endTimeMillis = start + 600_000L,
            durationSeconds = 600,
            workoutType = WorkoutType.RUNNING,
            restingHeartRate = 60,
            estimatedMaxHeartRate = 195,
            averageHeartRate = 155f,
            heartRateSamples = samples
        )

        val result = calc.execute(listOf(session)).single()
        assertNull(result.heartRateRecovery)
    }

    @Test
    fun fitnessTrendEngine_usesRawAcwrAndCtlSlopeFollowsCtl() {
        val engine = FitnessTrendEngine()
        val dayMs = TimeUnit.DAYS.toMillis(1)
        val start = System.currentTimeMillis() - (25 * dayMs)
        val sessions = (0..24).map { day ->
            WorkoutSession(
                sessionId = "w_$day",
                startTimeMillis = start + day * dayMs,
                endTimeMillis = start + day * dayMs + 3_600_000L,
                durationSeconds = 3600,
                workoutType = WorkoutType.RUNNING,
                trimpScore = 100f
            )
        }

        val history = engine.calculateDailyHistory(sessions, start + 24 * dayMs)
        val day1Acwr = history.first().load.acwr
        val latest = history.last()

        assertTrue("Cold-start ACWR is descriptive and is not maturity-damped", day1Acwr > 1.5f)
        assertTrue("Monotonic ramp should produce positive ctlSlope (${latest.fitness.ctlSlope})", latest.fitness.ctlSlope > 0f)
    }

    @Test
    fun trainingLoadAnalyzer_monotonyIsBoundedEvenForIdenticalDailyLoads() {
        val analyzer = TrainingLoadAnalyzer()
        val now = System.currentTimeMillis()
        val dayMs = TimeUnit.DAYS.toMillis(1)
        val sessions = (0..6).map { offset ->
            WorkoutSession(
                sessionId = "const_$offset",
                startTimeMillis = now - offset * dayMs,
                endTimeMillis = now - offset * dayMs + 1_800_000L,
                durationSeconds = 1800,
                workoutType = WorkoutType.RUNNING,
                trimpScore = 50f
            )
        }

        val load = analyzer.calculateLoadMetrics(sessions, FitnessMetrics(ctl = 30f, ctl28 = 30f, atl = 30f, tsb = 0f), now)
        assertTrue(load.monotony in 0f..5f)
        assertTrue(load.strain.isFinite() && load.strain <= 350f * 5f)
    }

    @Test
    fun loadForecaster_usesOnlyExplicitPlannedLoadInputs() {
        val forecaster = LoadForecaster()
        val currentDay = 20_000L
        val noSchedule = forecaster.forecast(currentDay, mapOf(currentDay to 40.0), emptyList())
        assertTrue(noSchedule.isEmpty())
        val explicit = forecaster.forecast(currentDay, mapOf(currentDay to 40.0),
            listOf(PlannedDailyLoad(currentDay + 1, 60.0)))
        assertEquals(listOf(currentDay + 1), explicit.map { it.day })
        assertEquals(60.0, explicit.single().dailyLoad, 0.001)
    }

    @Test
    fun predictionMath_clampsRiskZScoresAndPreventsZeroStdExplosion() {
        val constantHistory = (0..28).map {
            M4_RiskDay(
                acwr = 1.0f,
                monotony = 1.5f,
                strain = 300f,
                ctlSlope = 0.2f,
                efficiencyDecay = 0f,
                autonomicInstability = 0f,
                loadJump = 0f
            )
        }
        val spikeDay = constantHistory.last().copy(autonomicInstability = 50f, strain = 5000f)
        val normalized = PredictionMath.normalizeRiskSequence(constantHistory + spikeDay)
        val last = normalized.last()

        assertTrue(last.autonomicInstability in -8f..8f)
        assertTrue(last.strain in -8f..8f)
    }

    @Test
    fun analyzeTrends_reportsInsufficientReadinessAndNoInventedRisk() {
        val useCase = AnalyzeTrainingTrendsUseCase(fakePipeline)
        val now = System.currentTimeMillis()
        val dayMs = TimeUnit.DAYS.toMillis(1)
        // Only 2 workouts 30 days apart: gap-filling injects 29 synthetic rest days,
        // but confidence must remain LOW because active workout days < 4.
        val sessions = listOf(
            WorkoutSession(
                sessionId = "s1",
                startTimeMillis = now - 30 * dayMs,
                endTimeMillis = now - 30 * dayMs + 1_800_000L,
                durationSeconds = 1800,
                workoutType = WorkoutType.RUNNING,
                trimpScore = 60f,
                banisterTrimp = 60f,
                estimatedVo2Max = 48f
            ),
            WorkoutSession(
                sessionId = "s2",
                startTimeMillis = now - dayMs,
                endTimeMillis = now - dayMs + 1_800_000L,
                durationSeconds = 1800,
                workoutType = WorkoutType.RUNNING,
                trimpScore = 60f,
                banisterTrimp = 60f,
                estimatedVo2Max = 48f
            )
        )

        val trends = useCase.execute(sessions)
        assertEquals(DataConfidence.LOW, trends.confidence)
        assertNull(trends.readinessScore)
        assertTrue(trends.intelligence.predictedReadinessImpact.isEmpty())
        assertEquals(0f, trends.intelligence.mlRiskScore, 0f)
        assertNull(trends.intelligence.recoveryEndTimeMillis)
    }

    @Test
    fun syncedRestDay_preservesBiometricsWhileExcludedFromActualWorkouts() {
        val now = System.currentTimeMillis()
        val syncedRestDay = WorkoutSession(
            sessionId = "REST_20800",
            startTimeMillis = now - 3_600_000L,
            endTimeMillis = now,
            durationSeconds = 0,
            workoutType = WorkoutType.OTHER,
            hrvRmssd = 72f,
            restingHeartRate = 52,
            sleepHours = 8.2f,
            isHrvEstimated = false,
            isRestingHrEstimated = false,
            notes = "Rest Day (Sleep Synced)"
        )
        val syntheticRest = TrainingDataUtils.fillTrainingGaps(
            listOf(syncedRestDay),
            untilTimestamp = now + TimeUnit.DAYS.toMillis(2)
        ).first { TrainingDataUtils.isSyntheticRestDay(it) }

        assertTrue(!TrainingDataUtils.isActualWorkout(syncedRestDay))
        assertTrue(!TrainingDataUtils.isSyntheticRestDay(syncedRestDay))
        assertTrue(!TrainingDataUtils.isActualWorkout(syntheticRest))
        assertTrue(TrainingDataUtils.isSyntheticRestDay(syntheticRest))

        val profile = TrainingIntelligenceEngine().calculatePhysiologyProfile(listOf(syncedRestDay, syntheticRest))
        assertEquals(72f, profile.hrvBaseline.mediumTerm28d ?: 0f, 0.01f)
        assertEquals(52f, profile.rollingRestingHr.mediumTerm28d ?: 0f, 0.01f)
        assertEquals(0, profile.consistencyStreakDays)
    }
}
