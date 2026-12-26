package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.HeartRateSample

data class AcceptedHrInterval(val startMillis: Long, val endMillis: Long, val startBpm: Double, val endBpm: Double, val durationMillis: Long, val confidence: Double)

object HeartRateIntervalValidator {
    fun validate(samples: List<HeartRateSample>, workoutStartMillis: Long, workoutEndMillis: Long, maxGapMillis: Long = 15_000L): List<AcceptedHrInterval> {
        if (workoutEndMillis <= workoutStartMillis || maxGapMillis <= 0) return emptyList()
        val ordered = samples.asSequence().filter { it.bpm in 25..240 && it.confidence.isFinite() && it.confidence in 0f..1f }
            .groupBy { it.timestampMillis }.map { (_, sameTime) -> sameTime.sortedWith(compareByDescending<HeartRateSample> { it.confidence }.thenBy { it.bpm }).first() }
            .sortedBy { it.timestampMillis }
        return ordered.zipWithNext().mapNotNull { (a, b) ->
            val gap = b.timestampMillis - a.timestampMillis
            if (gap <= 0 || gap > maxGapMillis) return@mapNotNull null
            val start = maxOf(a.timestampMillis, workoutStartMillis)
            val end = minOf(b.timestampMillis, workoutEndMillis)
            if (end <= start) return@mapNotNull null
            fun interpolate(t: Long): Double = a.bpm + (b.bpm - a.bpm) * ((t - a.timestampMillis).toDouble() / gap)
            AcceptedHrInterval(start, end, interpolate(start), interpolate(end), end - start, minOf(a.confidence, b.confidence).toDouble())
        }
    }
}
