package com.jay.fitnessanalyzer.domain.physiology.vo2

/** Exact 12-minute protocol only; arbitrary workout distance is not normalized into this test. */
object CooperTestEstimator {
    fun estimate(distanceMeters: Double, durationSeconds: Long, ageYears: Int?): Double? {
        if (durationSeconds != 720L || !distanceMeters.isFinite() || distanceMeters !in 500.0..10_000.0) return null
        if (ageYears != null && ageYears < 18) return null
        return ((distanceMeters - 504.9) / 44.73).takeIf { it in 10.0..100.0 }
    }
}
