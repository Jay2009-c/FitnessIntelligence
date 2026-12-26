package com.jay.fitnessanctuary.domain.physiology.vo2

/** Population prior only; callers must provide actual RHR and independently established HRmax. */
object UthPriorEstimator {
    fun estimate(restingHrBpm: Double?, measuredMaxHrBpm: Double?, ageYears: Int?): Double? {
        if (ageYears != null && ageYears < 18) return null
        val resting = restingHrBpm?.takeIf { it.isFinite() && it in 30.0..120.0 } ?: return null
        val maximum = measuredMaxHrBpm?.takeIf { it.isFinite() && it in 120.0..240.0 } ?: return null
        if (maximum <= resting) return null
        return (15.3 * maximum / resting).takeIf { it in 10.0..100.0 }
    }
}
