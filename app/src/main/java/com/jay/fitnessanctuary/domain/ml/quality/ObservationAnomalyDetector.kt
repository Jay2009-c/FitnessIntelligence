package com.jay.fitnessanctuary.domain.ml.quality

import kotlin.math.abs

data class AnomalyAssessment(val flaggedIndices: Set<Int>, val robustScores: List<Double>)

/** Flags suspicious values without deleting observations or imposing physiological bounds. */
object ObservationAnomalyDetector {
    fun assess(values: List<Double>, threshold: Double = 3.5): AnomalyAssessment {
        require(threshold > 0.0 && threshold.isFinite())
        val valid = values.filter { it.isFinite() }.sorted()
        if (valid.size < 3) return AnomalyAssessment(emptySet(), List(values.size) { Double.NaN })
        val center = median(valid)
        val mad = median(valid.map { abs(it - center) }.sorted())
        val scale = maxOf(1.4826 * mad, 1e-12)
        val scores = values.map { if (it.isFinite()) (it - center) / scale else Double.NaN }
        return AnomalyAssessment(scores.mapIndexedNotNull { index, score -> index.takeIf { score.isFinite() && abs(score) > threshold } }.toSet(), scores)
    }

    private fun median(values: List<Double>): Double {
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2.0
    }
}
