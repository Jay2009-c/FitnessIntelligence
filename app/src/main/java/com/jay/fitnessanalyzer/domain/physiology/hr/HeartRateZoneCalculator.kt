package com.jay.fitnessanalyzer.domain.physiology.hr

import com.jay.fitnessanalyzer.domain.model.HeartRateSample

data class HeartRateZoneResult(val zoneSeconds: List<Long>, val coveredSeconds: Long, val sessionSeconds: Long) {
    val coverageRatio: Double get() = if (sessionSeconds > 0) coveredSeconds.toDouble() / sessionSeconds else 0.0
}

object HeartRateZoneCalculator {
    /** Uses explicit HR reserve boundaries and counts only observed intervals, capped at 15 s. */
    fun calculate(samples: List<HeartRateSample>, restingHr: Double, maxHr: Double, startMillis: Long, endMillis: Long): HeartRateZoneResult? {
        if (maxHr <= restingHr || endMillis <= startMillis) return null
        val zones = LongArray(5)
        var covered = 0L
        samples.filter { it.bpm in 25..240 }.distinctBy { it.timestampMillis }.sortedBy { it.timestampMillis }
            .zipWithNext().forEach { (a, b) ->
                val gapMillis = b.timestampMillis - a.timestampMillis
                if (gapMillis in 1..60_000L) {
                    val seconds = minOf(gapMillis, 15_000L) / 1000L
                    val intensity = (((a.bpm + b.bpm) / 2.0) - restingHr) / (maxHr - restingHr)
                    val index = when {
                        intensity < 0.56 -> 0
                        intensity < 0.68 -> 1
                        intensity < 0.78 -> 2
                        intensity < 0.90 -> 3
                        else -> 4
                    }
                    zones[index] += seconds
                    covered += seconds
                }
            }
        return HeartRateZoneResult(zones.toList(), covered, (endMillis - startMillis) / 1000L)
    }
}
