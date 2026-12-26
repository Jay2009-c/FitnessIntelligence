package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import com.jay.fitnessanalyzer.domain.model.observation.MeasurementProvenance
import com.jay.fitnessanalyzer.domain.model.observation.ObservationMetric
import com.jay.fitnessanalyzer.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanalyzer.domain.physiology.hr.HeartRateFeatureCalculator
import com.jay.fitnessanalyzer.domain.physiology.load.DailyObservationStatus
import com.jay.fitnessanalyzer.domain.physiology.load.LoadStateCalculator
import com.jay.fitnessanalyzer.domain.physiology.load.StatusAwareDailyLoad
import com.jay.fitnessanalyzer.domain.personalization.PersonalBaselineEstimator
import org.junit.Assert.*
import org.junit.Test

class ObservationIntegrityTest {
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
