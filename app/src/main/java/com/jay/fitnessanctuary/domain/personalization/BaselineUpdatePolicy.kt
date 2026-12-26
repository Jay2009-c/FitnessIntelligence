package com.jay.fitnessanctuary.domain.personalization

data class BaselineUpdatePolicy(val minimumSamples: Int = 3, val minimumDistinctDays: Int = 3, val maximumAgeDays: Long = 28L, val version: String = "2") {
    init { require(minimumSamples >= 1 && minimumDistinctDays >= 1 && maximumAgeDays > 0L) }
    fun isUsable(sampleCount: Int, distinctDayCount: Int, lastObservationMillis: Long?, asOfTimestampMillis: Long): Boolean =
        sampleCount >= minimumSamples && distinctDayCount >= minimumDistinctDays && lastObservationMillis != null && lastObservationMillis <= asOfTimestampMillis &&
            asOfTimestampMillis - lastObservationMillis <= maximumAgeDays * 86_400_000L
}
