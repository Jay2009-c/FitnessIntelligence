package com.jay.fitnessanctuary.domain.physiology.hr

import com.jay.fitnessanctuary.domain.model.HeartRateSample
import com.jay.fitnessanctuary.domain.quality.HeartRateIntervalValidator

data class HeartRateZoneResult(val zoneSeconds: List<Long>, val coveredSeconds: Long, val sessionSeconds: Long) {
    val coverageRatio: Double get() = if (sessionSeconds > 0) coveredSeconds.toDouble() / sessionSeconds else 0.0
}

object HeartRateZoneCalculator {
    const val METHOD_ID = "hrr_zones_v1"
    /** Five HRR zones; duration comes only from shared accepted and workout-clipped intervals. */
    fun calculate(samples: List<HeartRateSample>, restingHr: Double, maxHr: Double, startMillis: Long, endMillis: Long,
                  minimumCoverage: Double = 0.5): HeartRateZoneResult? {
        if (!restingHr.isFinite() || !maxHr.isFinite() || maxHr <= restingHr || endMillis <= startMillis || minimumCoverage !in 0.0..1.0) return null
        val zones = LongArray(5)
        var covered = 0L
        HeartRateIntervalValidator.validate(samples, startMillis, endMillis).forEach { interval ->
                    val seconds = interval.durationMillis / 1000L
                    val intensity = ((((interval.startBpm + interval.endBpm) / 2.0) - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.0)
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
        val sessionSeconds = (endMillis - startMillis) / 1000L
        if (sessionSeconds <= 0 || covered.toDouble() / sessionSeconds < minimumCoverage) return null
        return HeartRateZoneResult(zones.toList(), covered, sessionSeconds)
    }
}
