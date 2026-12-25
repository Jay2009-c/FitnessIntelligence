package com.jay.fitnessanalyzer.domain.physiology.hr

import com.jay.fitnessanalyzer.domain.model.HeartRateSample

data class TimeWeightedHeartRate(val bpm: Double, val coveredDurationMillis: Long, val coverageRatio: Double)

object HeartRateFeatureCalculator {
    fun timeWeightedAverage(samples: List<HeartRateSample>, startMillis: Long, endMillis: Long, maxGapMillis: Long = 15_000L): TimeWeightedHeartRate? {
        if (endMillis <= startMillis) return null
        val ordered = samples.filter { it.bpm in 25..240 }.distinctBy { it.timestampMillis }.sortedBy { it.timestampMillis }
        if (ordered.size < 2) return null
        var weighted = 0.0
        var covered = 0L
        ordered.zipWithNext().forEach { (a, b) ->
            val rawGap = b.timestampMillis - a.timestampMillis
            if (rawGap > 0L) {
                val clippedStart = maxOf(a.timestampMillis, startMillis)
                val clippedEnd = minOf(b.timestampMillis, endMillis)
                val duration = minOf(clippedEnd - clippedStart, maxGapMillis)
                if (duration > 0) { weighted += ((a.bpm + b.bpm) / 2.0) * duration; covered += duration }
            }
        }
        if (covered <= 0L) return null
        return TimeWeightedHeartRate(weighted / covered, covered, (covered.toDouble() / (endMillis - startMillis)).coerceIn(0.0, 1.0))
    }
}
