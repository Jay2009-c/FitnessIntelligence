package com.jay.fitnessanctuary.domain.model.metric

data class PersonalBaselineSnapshot(
    val metricKey: String,
    val modalityKey: String,
    val robustLocation: Double?,
    val robustScale: Double?,
    val sampleCount: Int,
    val firstObservationMillis: Long?,
    val lastObservationMillis: Long?,
    val asOfTimestampMillis: Long,
    val parameterVersion: String,
)
