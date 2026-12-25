package com.jay.fitnessanalyzer.domain.physiology.load

import com.jay.fitnessanalyzer.domain.model.HeartRateSample
import kotlin.math.exp

object BanisterTrimpCalculator {
    fun calculate(samples: List<HeartRateSample>, durationSeconds: Long, restingHr: Double, maxHr: Double, isMale: Boolean?): Double? {
        if (durationSeconds <= 0L || isMale == null || maxHr <= restingHr) return null
        val ordered = samples.filter { it.bpm in 25..240 }.sortedBy { it.timestampMillis }
        if (ordered.size < 2) return null
        val a = if (isMale) 0.64 else 0.86
        val b = if (isMale) 1.92 else 1.67
        var result = 0.0
        ordered.zipWithNext().forEach { (first, second) ->
            val seconds = ((second.timestampMillis - first.timestampMillis) / 1000.0).coerceIn(0.0, 15.0)
            if (seconds > 0.0) {
                val hrr = (((first.bpm + second.bpm) / 2.0 - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.0)
                result += (seconds / 60.0) * hrr * a * exp(b * hrr)
            }
        }
        return result.takeIf { it.isFinite() }
    }
}
