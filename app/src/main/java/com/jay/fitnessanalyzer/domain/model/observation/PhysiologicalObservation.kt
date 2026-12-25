package com.jay.fitnessanalyzer.domain.model.observation

enum class ObservationMetric { HEART_RATE, HRV_RMSSD, RESTING_HEART_RATE, SLEEP_DURATION, STEPS, DISTANCE, POWER, PACE, TEMPERATURE, SESSION_RPE }
enum class SourceQuality { UNKNOWN, LOW, MODERATE, HIGH }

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
)
