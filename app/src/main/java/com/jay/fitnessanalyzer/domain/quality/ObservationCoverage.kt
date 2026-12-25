package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import com.jay.fitnessanalyzer.domain.model.quality.QualityAssessment

object ObservationCoverage {
    fun fromHeartRate(samples: List<HeartRateSample>, startMillis: Long, endMillis: Long, maxGapMillis: Long = 15_000L): QualityAssessment {
        val ordered = samples.sortedBy { it.timestampMillis }
        val valid = ordered.filter { it.timestampMillis in startMillis..endMillis && it.bpm in 25..240 && it.confidence.isFinite() && it.confidence > 0f }
        var covered = 0L
        var longestGap = 0L
        valid.zipWithNext().forEach { (a, b) ->
            val gap = b.timestampMillis - a.timestampMillis
            if (gap > 0) {
                longestGap = maxOf(longestGap, gap)
                val clippedStart = maxOf(a.timestampMillis, startMillis)
                val clippedEnd = minOf(b.timestampMillis, endMillis)
                covered += (clippedEnd - clippedStart).coerceAtLeast(0L).coerceAtMost(maxGapMillis)
            }
        }
        val duration = (endMillis - startMillis).coerceAtLeast(0L)
        return QualityAssessment(valid.size, samples.size, covered, if (duration > 0L) (covered.toDouble() / duration).coerceIn(0.0, 1.0) else null,
            buildSet { if (longestGap > maxGapMillis) add("LONG_GAP") ; if (valid.size != samples.size) add("INVALID_SAMPLES") })
    }
}
