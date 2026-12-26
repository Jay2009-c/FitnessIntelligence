package com.jay.fitnessanctuary.domain.physiology.hr

import kotlin.math.ln
import kotlin.math.sqrt

data class HrvBaseline(val medianLnRmssd: Double, val robustScale: Double, val sampleCount: Int)

object HrvBaselineCalculator {
    /** Values must be actual RMSSD records supplied by the caller, never imputed or source-estimated. */
    fun calculate(actualRmssdMillis: List<Double>): HrvBaseline? {
        val values = actualRmssdMillis.filter { it.isFinite() && it > 0.0 }.map(::ln).sorted()
        if (values.size < 3) return null
        val center = median(values)
        val scale = 1.4826 * median(values.map { kotlin.math.abs(it - center) }.sorted())
        return HrvBaseline(center, maxOf(scale, sqrt(1e-12)), values.size)
    }

    private fun median(values: List<Double>): Double {
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2.0
    }
}
