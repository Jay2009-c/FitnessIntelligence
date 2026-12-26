package com.jay.fitnessanalyzer.domain.physiology.hr

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import com.jay.fitnessanalyzer.domain.quality.HeartRateIntervalValidator

data class TimeWeightedHeartRate(val bpm: Double, val coveredDurationMillis: Long, val coverageRatio: Double)

object HeartRateFeatureCalculator {
    fun timeWeightedAverage(samples: List<HeartRateSample>, startMillis: Long, endMillis: Long, maxGapMillis: Long = 15_000L): TimeWeightedHeartRate? {
        if (endMillis <= startMillis) return null
        var weighted = 0.0
        var covered = 0L
        HeartRateIntervalValidator.validate(samples, startMillis, endMillis, maxGapMillis).forEach { interval ->
            weighted += ((interval.startBpm + interval.endBpm) / 2.0) * interval.durationMillis
            covered += interval.durationMillis
        }
        if (covered <= 0L) return null
        return TimeWeightedHeartRate(weighted / covered, covered, (covered.toDouble() / (endMillis - startMillis)).coerceIn(0.0, 1.0))
    }
}
