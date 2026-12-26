package com.jay.fitnessanctuary.domain.usecase

import com.jay.fitnessanctuary.domain.model.HeartRateSample
import com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance
import com.jay.fitnessanctuary.domain.model.observation.ObservationMetric
import com.jay.fitnessanctuary.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanctuary.domain.physiology.hr.HeartRateFeatureCalculator
import com.jay.fitnessanctuary.domain.physiology.load.DailyObservationStatus
import com.jay.fitnessanctuary.domain.physiology.load.LoadStateCalculator
import com.jay.fitnessanctuary.domain.physiology.load.StatusAwareDailyLoad
import com.jay.fitnessanctuary.domain.personalization.PersonalBaselineEstimator
import com.jay.fitnessanctuary.domain.model.metric.PersonalBaselineSnapshot
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.domain.model.WorkoutType
import com.jay.fitnessanctuary.domain.quality.SyncPermissionPolicy
import com.jay.fitnessanctuary.data.repository.CanonicalObservationMapper
import org.junit.Assert.*
import org.junit.Test

class ObservationIntegrityTest {
    @Test fun physiologyUsesOnlyBaselineAvailableAtSessionCutoff() {
        val session = WorkoutSession("s", startTimeMillis = 100, endTimeMillis = 200, durationSeconds = 100,
            workoutType = WorkoutType.RUNNING, hrvRmssd = 50f, hrvObservationTimeMillis = 150)
        val prior = PersonalBaselineSnapshot("HRV_RMSSD", "DAILY_AUTONOMIC", 40.0, 5.0, 8, 1, 90, 90, "v1")
        val future = PersonalBaselineSnapshot("HRV_RMSSD", "DAILY_AUTONOMIC", 45.0, 5.0, 8, 1, 210, 220, "v1")
        val withBoth = AnalyzeTrainingStateUseCase().analyze(listOf(session), 250, availableBaselines = listOf(prior, future))
        val estimate = withBoth.sessionEstimates.getValue("s").single { it.methodId.startsWith("personal_hrv_mad_z") }
        assertEquals(2.0, estimate.value!!, 0.0001)
        assertTrue(estimate.evidence.any { it.name.contains(":90:") })
    }
    @Test fun missingPermissionOnlyBlocksItsOwnSource() {
        assertEquals("PERMISSION_MISSING", SyncPermissionPolicy.statusFor("hrv", setOf("hrv")))
        assertEquals("COMPLETE", SyncPermissionPolicy.statusFor("exercise", setOf("hrv")))
        assertEquals("PARTIAL_PERMISSION", SyncPermissionPolicy.processingStatus(setOf("hrv"), true))
    }
    @Test fun longHeartRateGapDoesNotBecomeCoverage() {
        val result = HeartRateFeatureCalculator.timeWeightedAverage(listOf(
            HeartRateSample(0, 100), HeartRateSample(10_000, 120), HeartRateSample(60_000, 130)
        ), 0, 60_000)
        assertNotNull(result)
        assertEquals(10_000L, result!!.coveredDurationMillis)
        assertEquals(110.0, result.bpm, 0.001)
    }

    @Test fun baselineDeduplicatesAndKeepsZeroScale() {
        val samples = (1L..3L).map { day ->
            PhysiologicalObservation("id$day", "u", ObservationMetric.HRV_RMSSD, 42.0, "ms", day * 86_400_000,
                sourceRecordId = "source$day", provenance = MeasurementProvenance.DIRECT_HEALTH_CONNECT,
                modalityKey = "DAILY_AUTONOMIC")
        } + PhysiologicalObservation("duplicate", "u", ObservationMetric.HRV_RMSSD, 42.0, "ms", 86_400_000,
            sourceRecordId = "source1", provenance = MeasurementProvenance.DIRECT_HEALTH_CONNECT, modalityKey = "DAILY_AUTONOMIC")
        val baseline = PersonalBaselineEstimator().estimate("HRV_RMSSD", "DAILY_AUTONOMIC", samples, 4 * 86_400_000)
        assertEquals(3, baseline.sampleCount)
        assertEquals(42.0, baseline.robustLocation!!, 0.0)
        assertEquals(0.0, baseline.robustScale!!, 0.0)
    }

    @Test fun canonicalMapperDeduplicatesOverlappingWorkoutAssociationsBySourceIdentity() {
        val canonical = PhysiologicalObservation("canonical-id", "u", ObservationMetric.HRV_RMSSD, 41.0, "ms", 100,
            sourcePackage = "provider", sourceRecordId = "record-1", modalityKey = "DAILY_AUTONOMIC",
            provenance = MeasurementProvenance.DIRECT_HEALTH_CONNECT)
        val associatedWithWorkout = canonical.copy(observationId = "workout-id:HRV_RMSSD:100")
        val result = CanonicalObservationMapper.deduplicateObservations(listOf(associatedWithWorkout, canonical))
        assertEquals(1, result.size)
    }

    @Test fun unknownDayInvalidatesLoadStateInsteadOfBecomingRestDay() {
        val states = LoadStateCalculator.calculateStatusAware(mapOf(
            1L to StatusAwareDailyLoad(10.0, DailyObservationStatus.COMPLETE_WITH_LOAD),
            2L to StatusAwareDailyLoad(null, DailyObservationStatus.SYNC_FAILED),
            3L to StatusAwareDailyLoad(0.0, DailyObservationStatus.COMPLETE_NO_WORKOUT)
        ), "test")
        assertNotNull(states[0].atl7)
        assertNull(states[1].atl7)
        assertNull(states[2].atl7)
    }
}
