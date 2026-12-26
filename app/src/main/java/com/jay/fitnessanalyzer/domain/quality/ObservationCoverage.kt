package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import com.jay.fitnessanalyzer.domain.model.quality.QualityAssessment

object ObservationCoverage {
    fun fromHeartRate(samples: List<HeartRateSample>, startMillis: Long, endMillis: Long, maxGapMillis: Long = 15_000L): QualityAssessment {
        val intervals = HeartRateIntervalValidator.validate(samples, startMillis, endMillis, maxGapMillis)
        val covered = intervals.sumOf { it.durationMillis }
        val valid = samples.filter { it.bpm in 25..240 && it.confidence.isFinite() && it.confidence in 0f..1f }
        val duration = (endMillis - startMillis).coerceAtLeast(0L)
        return QualityAssessment(valid.size, samples.size, covered, if (duration > 0L) (covered.toDouble() / duration).coerceIn(0.0, 1.0) else null,
            buildSet { if (intervals.size < valid.size - 1) add("LONG_GAP_OR_OUTSIDE_SESSION"); if (valid.size != samples.size) add("INVALID_SAMPLES") })
    }
}
