package com.jay.fitnessanctuary.domain.model.observation

enum class ObservationMetric { HEART_RATE, HRV_RMSSD, RESTING_HEART_RATE, SLEEP_DURATION, TIME_IN_BED, STEPS, DISTANCE, POWER, PACE, TEMPERATURE, SESSION_RPE }
enum class SourceQuality { UNKNOWN, LOW, MODERATE, HIGH }
enum class MeasurementProvenance { DIRECT_HEALTH_CONNECT, DIRECT_WEARABLE, USER_REPORTED, USER_ENTERED, DEVICE_DERIVED, APP_DERIVED, POPULATION_PRIOR, UNKNOWN }

data class PhysiologicalObservation<T>(
    val observationId: String,
    val userKey: String,
    val metric: ObservationMetric,
    val value: T,
    val unit: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long? = null,
    val sourcePackage: String? = null,
    val sourceRecordId: String? = null,
    val sourceDevice: String? = null,
    val isEstimatedBySource: Boolean = false,
    val sourceQuality: SourceQuality = SourceQuality.UNKNOWN,
    val importVersion: Int = 1,
    val modalityKey: String = "unspecified",
    val provenance: MeasurementProvenance = MeasurementProvenance.UNKNOWN,
)
