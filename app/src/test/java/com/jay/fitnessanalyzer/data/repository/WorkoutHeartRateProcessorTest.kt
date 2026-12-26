package com.jay.fitnessanctuary.data.repository

import com.jay.fitnessanctuary.domain.model.HeartRateSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutHeartRateProcessorTest {

    @Test
    fun mergeWorkoutHeartRateSamples_dropsOverlappingOneMinuteSamplesWhenOneSecondStreamExists() {
        val start = 1_700_000_000_000L
        val end = start + 600_000L // 10 minutes

        // 1 Hz workout stream (105..110 bpm)
        val highFreqSamples = (0..600).map { sec ->
            HeartRateSample(start + sec * 1_000L, 105 + (sec % 5))
        }
        // Overlapping 5-minute block of 1-min background samples (120 bpm)
        val bgSamples = (1..5).map { min ->
            HeartRateSample(start + min * 60_000L, 120)
        }

        val merged = WorkoutHeartRateProcessor.mergeWorkoutHeartRateSamples(
            seriesList = listOf(
                RawHeartRateSeries("com.xiaomi.wearable", start + 60_000L, start + 300_000L, bgSamples),
                RawHeartRateSeries("com.xiaomi.wearable", start, end, highFreqSamples)
            ),
            workoutStartMillis = start,
            workoutEndMillis = end,
            preferredPackage = "com.xiaomi.wearable"
        )

        assertEquals(601, merged.size)
        assertFalse("Overlapping 1-min 120 bpm samples must not pollute the 1-sec stream", merged.any { it.bpm == 120 })
    }

    @Test
    fun mergeWorkoutHeartRateSamples_fillsGenuineGapsWithLowerFrequencySamples() {
        val start = 1_700_000_000_000L
        val end = start + 300_000L // 5 minutes

        // 1 Hz stream only during minute 0..1 and minute 4..5 (leaving minutes 1..4 missing)
        val highFreqPart1 = (0..60).map { sec -> HeartRateSample(start + sec * 1_000L, 110) }
        val highFreqPart2 = (240..300).map { sec -> HeartRateSample(start + sec * 1_000L, 110) }
        val bgSamples = (0..5).map { min -> HeartRateSample(start + min * 60_000L, 130) }

        val merged = WorkoutHeartRateProcessor.mergeWorkoutHeartRateSamples(
            seriesList = listOf(
                RawHeartRateSeries("com.xiaomi.wearable", start, start + 60_000L, highFreqPart1),
                RawHeartRateSeries("com.xiaomi.wearable", start + 240_000L, end, highFreqPart2),
                RawHeartRateSeries("com.xiaomi.wearable", start, end, bgSamples, isSessionWide = false)
            ),
            workoutStartMillis = start,
            workoutEndMillis = end,
            preferredPackage = "com.xiaomi.wearable"
        )

        // Minutes 2 and 3 (t = 120s, 180s) are > 15s away from both 1-sec chunks, so they fill the gap.
        assertTrue(merged.any { it.timestampMillis == start + 120_000L && it.bpm == 130 })
        assertTrue(merged.any { it.timestampMillis == start + 180_000L && it.bpm == 130 })
        // Minutes 0, 1, 4, 5 stay at 110 from the 1-sec stream.
        assertEquals(110, merged.first { it.timestampMillis == start + 60_000L }.bpm)
    }

    @Test
    fun calculateTimeWeightedAverageHr_weightsByDurationNotSampleCount() {
        val start = 1_700_000_000_000L
        // First 5 minutes: 1-sec samples at 120 bpm (301 samples)
        val firstHalf = (0..300).map { sec -> HeartRateSample(start + sec * 1_000L, 120) }
        // Next 5 minutes: 1-min samples at 160 bpm (5 samples)
        val secondHalf = (1..5).map { min -> HeartRateSample(start + (300 + min * 60) * 1_000L, 160) }

        val avg = WorkoutHeartRateProcessor.calculateTimeWeightedAverageHr(firstHalf + secondHalf)!!
        // Equal 5-min segments at 120 and 160 (with one 60s transition averaging 140) -> ~138 bpm, NOT 120.7 bpm.
        assertEquals(138.0, avg, 2.0)
    }

    @Test
    fun mergeWorkoutHeartRateSamples_prioritizesSessionWideRecordOverShortBackgroundBlocks() {
        val start = 1_700_000_000_000L
        val end = start + 7_500_000L // 125 minutes (e.g., 05:39 - 07:44)

        // Exercise session-wide HR record (e.g. 05:39 - 07:44, 1-min samples at 140 bpm)
        val exerciseSamples = (0..125 step 2).map { min ->
            HeartRateSample(start + min * 60_000L, 140)
        }
        val exerciseSeries = RawHeartRateSeries(
            sourcePackage = "com.mi.health",
            startTimeMillis = start,
            endTimeMillis = end,
            samples = exerciseSamples,
            isSessionWide = true
        )

        // Fragmented 5-minute background blocks (05:40 - 05:44, 05:45 - 05:49 with 80 bpm)
        val bgBlock1Samples = (1..5).map { min -> HeartRateSample(start + min * 60_000L, 80) }
        val bgBlock1Series = RawHeartRateSeries(
            sourcePackage = "com.mi.health",
            startTimeMillis = start + 60_000L,
            endTimeMillis = start + 300_000L,
            samples = bgBlock1Samples,
            isSessionWide = false
        )

        val merged = WorkoutHeartRateProcessor.mergeWorkoutHeartRateSamples(
            seriesList = listOf(bgBlock1Series, exerciseSeries),
            workoutStartMillis = start,
            workoutEndMillis = end,
            preferredPackage = "com.mi.health"
        )

        // The session-wide exercise stream (140 bpm) must be prioritized over 5-min background blocks (80 bpm)
        assertTrue("Session-wide exercise stream must produce samples", merged.isNotEmpty())
        assertFalse("Overlapping 5-min background 80 bpm samples must not pollute session-wide exercise stream", merged.any { it.bpm == 80 })
        assertTrue("Merged samples should contain exercise stream 140 bpm samples", merged.all { it.bpm == 140 })
    }
}
