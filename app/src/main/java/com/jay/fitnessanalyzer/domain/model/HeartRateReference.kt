package com.jay.fitnessanalyzer.domain.model

import com.jay.fitnessanalyzer.domain.model.observation.MeasurementProvenance

data class HeartRateReference(
    val userKey: String,
    val restingHrBpm: Double?,
    val maxHrBpm: Double?,
    val restingHrSource: MeasurementProvenance?,
    val maxHrSource: MeasurementProvenance?,
    val measuredAtMillis: Long?,
    val verified: Boolean,
    val applicablePopulation: String?,
) {
    fun eligible(asOfMillis: Long): Boolean {
        val rest = restingHrBpm?.takeIf { it.isFinite() && it > 0 } ?: return false
        val max = maxHrBpm?.takeIf { it.isFinite() && it > rest } ?: return false
        val time = measuredAtMillis ?: return false
        return time <= asOfMillis && verified && restingHrSource in accepted && maxHrSource in accepted &&
            applicablePopulation in setOf("adult_conventional_banister_male", "adult_conventional_banister_female")
    }
    companion object {
        private val accepted = setOf(MeasurementProvenance.DIRECT_HEALTH_CONNECT, MeasurementProvenance.DIRECT_WEARABLE, MeasurementProvenance.USER_ENTERED)
    }
}
