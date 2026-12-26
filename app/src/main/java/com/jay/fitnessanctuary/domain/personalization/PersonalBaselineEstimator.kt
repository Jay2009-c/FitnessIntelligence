package com.jay.fitnessanctuary.domain.personalization

import com.jay.fitnessanctuary.domain.model.metric.PersonalBaselineSnapshot
import com.jay.fitnessanctuary.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanctuary.domain.model.observation.ObservationMetric
import com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance
import com.jay.fitnessanctuary.domain.model.observation.SourceQuality
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class PersonalBaselineEstimator {
    fun estimate(
        metricKey: String,
        modalityKey: String,
        observations: List<PhysiologicalObservation<out Number>>,
        asOfTimestampMillis: Long,
        windowDays: Long = 28L,
        userKey: String? = null,
    ): PersonalBaselineSnapshot {
        require(windowDays > 0L)
        val cutoff = asOfTimestampMillis - TimeUnit.DAYS.toMillis(windowDays)
        val expectedUnit = runCatching { ObservationMetric.valueOf(metricKey) }.getOrNull()?.let { metric ->
            when (metric) {
                ObservationMetric.HEART_RATE, ObservationMetric.RESTING_HEART_RATE -> "bpm"
                ObservationMetric.HRV_RMSSD -> "ms"
                ObservationMetric.SLEEP_DURATION, ObservationMetric.TIME_IN_BED -> "h"
                ObservationMetric.STEPS -> "count"
                ObservationMetric.DISTANCE -> "m"
                ObservationMetric.POWER -> "W"
                ObservationMetric.PACE -> "min/km"
                ObservationMetric.TEMPERATURE -> "C"
                ObservationMetric.SESSION_RPE -> "CR10"
            }
        }
        val eligible = observations.filter { observation ->
                observation.metric == runCatching { ObservationMetric.valueOf(metricKey) }.getOrNull() &&
                (userKey == null || observation.userKey == userKey) &&
                observation.modalityKey == modalityKey &&
                expectedUnit != null && observation.unit == expectedUnit &&
                observation.startTimeMillis in cutoff..asOfTimestampMillis &&
                !observation.isEstimatedBySource && observation.value.toDouble().isFinite() &&
                observation.sourceQuality != SourceQuality.LOW &&
                observation.provenance in setOf(MeasurementProvenance.DIRECT_HEALTH_CONNECT, MeasurementProvenance.DIRECT_WEARABLE, MeasurementProvenance.USER_ENTERED, MeasurementProvenance.USER_REPORTED)
        }.distinctBy { observation -> observation.sourceRecordId?.let {
            "${observation.userKey}:${observation.metric.name}:${observation.sourcePackage.orEmpty()}:$it"
        } ?: observation.observationId }.sortedBy { it.startTimeMillis }
        val values = eligible.map { it.value.toDouble() }.sorted()
        val location = values.takeIf { it.isNotEmpty() }?.let(::median)
        val scale = location?.let { center ->
            median(values.map { abs(it - center) }.sorted()) * 1.4826
        }
        return PersonalBaselineSnapshot(metricKey, modalityKey, location, scale, values.size,
            eligible.firstOrNull()?.startTimeMillis, eligible.lastOrNull()?.startTimeMillis,
            asOfTimestampMillis, "robust_median_mad_v1")
    }

    private fun median(values: List<Double>): Double {
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2.0
    }
}
