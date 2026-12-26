package com.jay.fitnessanalyzer.domain.physiology.load

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import com.jay.fitnessanalyzer.domain.quality.HeartRateIntervalValidator
import kotlin.math.exp

object BanisterTrimpCalculator {
    fun calculate(samples: List<HeartRateSample>, durationSeconds: Long, restingHr: Double, maxHr: Double, isMale: Boolean?,
                  workoutStartMillis: Long? = null, workoutEndMillis: Long? = null): Double? {
        if (durationSeconds <= 0L || isMale == null || !restingHr.isFinite() || !maxHr.isFinite() || restingHr <= 0 || maxHr <= restingHr) return null
        if (samples.size < 2) return null
        val start = workoutStartMillis ?: samples.minOf { it.timestampMillis }
        val end = workoutEndMillis ?: (start + durationSeconds * 1000)
        val intervals = HeartRateIntervalValidator.validate(samples, start, end)
        val coverage = intervals.sumOf { it.durationMillis }.toDouble() / (durationSeconds * 1000.0)
        if (coverage < 0.5 || intervals.isEmpty()) return null
        val a = if (isMale) 0.64 else 0.86
        val b = if (isMale) 1.92 else 1.67
        var result = 0.0
        intervals.forEach { interval ->
            val r1 = ((interval.startBpm - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.0)
            val r2 = ((interval.endBpm - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.0)
            fun g(r: Double) = a * r * exp(b * r)
            result += (interval.durationMillis / 60_000.0) * (g(r1) + g(r2)) / 2.0
        }
        return result.takeIf { it.isFinite() }
    }
}
