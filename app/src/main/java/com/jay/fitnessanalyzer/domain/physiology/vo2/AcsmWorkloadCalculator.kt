package com.jay.fitnessanalyzer.domain.physiology.vo2

/** ACSM equations estimate oxygen cost at the specified submaximal workload, never VO2max. */
object AcsmWorkloadCalculator {
    fun runningOxygenCost(speedMetersPerMinute: Double, gradeFraction: Double): Double? {
        if (!speedMetersPerMinute.isFinite() || speedMetersPerMinute <= 0.0 || !gradeFraction.isFinite() || gradeFraction !in -0.10..0.30) return null
        return (0.2 * speedMetersPerMinute + 0.9 * speedMetersPerMinute * gradeFraction + 3.5).takeIf { it > 0.0 }
    }

    fun walkingOxygenCost(speedMetersPerMinute: Double, gradeFraction: Double): Double? {
        if (!speedMetersPerMinute.isFinite() || speedMetersPerMinute !in 50.0..100.0 || !gradeFraction.isFinite() || gradeFraction !in -0.10..0.30) return null
        return (0.1 * speedMetersPerMinute + 1.8 * speedMetersPerMinute * gradeFraction + 3.5).takeIf { it > 0.0 }
    }

    fun cyclingOxygenCost(powerWatts: Double, bodyMassKg: Double): Double? {
        if (!powerWatts.isFinite() || powerWatts <= 0.0 || !bodyMassKg.isFinite() || bodyMassKg <= 0.0) return null
        return (10.8 * powerWatts / bodyMassKg + 7.0).takeIf { it.isFinite() }
    }
}
