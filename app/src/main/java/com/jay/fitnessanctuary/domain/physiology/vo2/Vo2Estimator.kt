package com.jay.fitnessanctuary.domain.physiology.vo2

/** Produces values only from exact eligible protocols; no unsupported weighted blend is used. */
class Vo2Estimator {
    fun cooperTest(distanceMeters: Double, durationSeconds: Long, ageYears: Int?): Double? =
        CooperTestEstimator.estimate(distanceMeters, durationSeconds, ageYears)

    fun uthPrior(restingHrBpm: Double?, measuredMaxHrBpm: Double?, ageYears: Int?): Double? =
        UthPriorEstimator.estimate(restingHrBpm, measuredMaxHrBpm, ageYears)

    fun workloadCostRunning(speedMetersPerMinute: Double, gradeFraction: Double): Double? =
        AcsmWorkloadCalculator.runningOxygenCost(speedMetersPerMinute, gradeFraction)
}
