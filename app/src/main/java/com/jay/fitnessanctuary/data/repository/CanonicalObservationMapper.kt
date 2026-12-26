package com.jay.fitnessanctuary.data.repository

import com.jay.fitnessanctuary.domain.model.observation.*
import java.security.MessageDigest

/** Deterministic identities and metric-specific context for source observations. */
object CanonicalObservationMapper {
    fun <T> map(metric: ObservationMetric, value: T, unit: String, timestampMillis: Long, userKey: String,
                sourcePackage: String?, sourceRecordId: String?, modalityKey: String, provenance: MeasurementProvenance,
                estimatedBySource: Boolean = false, endTimeMillis: Long? = null): PhysiologicalObservation<T> {
        val identity = listOf(userKey, sourcePackage.orEmpty(), sourceRecordId.orEmpty(), metric.name, timestampMillis.toString()).joinToString(":")
        val id = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
        return PhysiologicalObservation(id, userKey, metric, value, unit, timestampMillis, endTimeMillis, sourcePackage,
            sourceRecordId, isEstimatedBySource = estimatedBySource, modalityKey = modalityKey, provenance = provenance)
    }

    fun <T> deduplicateObservations(observations: List<PhysiologicalObservation<T>>): List<PhysiologicalObservation<T>> =
        observations.distinctBy { observation ->
            observation.sourceRecordId?.let {
                "${observation.userKey}:${observation.metric.name}:${observation.sourcePackage.orEmpty()}:$it"
            } ?: observation.observationId
        }.sortedWith(compareBy<PhysiologicalObservation<T>> { it.startTimeMillis }.thenBy { it.observationId })
}
