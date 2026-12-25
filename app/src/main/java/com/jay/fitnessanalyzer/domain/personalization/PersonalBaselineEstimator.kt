package com.jay.fitnessanalyzer.domain.personalization

import com.jay.fitnessanalyzer.domain.model.metric.PersonalBaselineSnapshot
import com.jay.fitnessanalyzer.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanalyzer.domain.model.observation.ObservationMetric
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class PersonalBaselineEstimator {
    fun estimate(
        metricKey: String,
        modalityKey: String,
        observations: List<PhysiologicalObservation<out Number>>,
        asOfTimestampMillis: Long,
        windowDays: Long = 28L,
    ): PersonalBaselineSnapshot {
        require(windowDays > 0L)
        val cutoff = asOfTimestampMillis - TimeUnit.DAYS.toMillis(windowDays)
        val eligible = observations.filter { observation ->
                observation.metric == runCatching { ObservationMetric.valueOf(metricKey) }.getOrNull() &&
                observation.modalityKey == modalityKey &&
                observation.startTimeMillis in cutoff..asOfTimestampMillis &&
                !observation.isEstimatedBySource && observation.value.toDouble().isFinite()
        }.sortedBy { it.startTimeMillis }
        val values = eligible.map { it.value.toDouble() }.sorted()
        val location = values.takeIf { it.isNotEmpty() }?.let(::median)
        val scale = location?.let { center ->
            median(values.map { abs(it - center) }.sorted()) * 1.4826
        }?.takeIf { it > 0.0 }
        return PersonalBaselineSnapshot(metricKey, modalityKey, location, scale, values.size,
            eligible.firstOrNull()?.startTimeMillis, eligible.lastOrNull()?.startTimeMillis,
            asOfTimestampMillis, "robust_median_mad_v1")
    }

    private fun median(values: List<Double>): Double {
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2.0
    }
}
