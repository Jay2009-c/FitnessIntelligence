package com.jay.fitnessanalyzer.domain.personalization

data class BaselineUpdatePolicy(val minimumSamples: Int = 3, val maximumAgeDays: Long = 28L, val version: String = "1") {
    init { require(minimumSamples >= 1 && maximumAgeDays > 0L) }
    fun isUsable(sampleCount: Int, lastObservationMillis: Long?, asOfTimestampMillis: Long): Boolean =
        sampleCount >= minimumSamples && lastObservationMillis != null && lastObservationMillis <= asOfTimestampMillis &&
            asOfTimestampMillis - lastObservationMillis <= maximumAgeDays * 86_400_000L
}
