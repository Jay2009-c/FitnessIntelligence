package com.jay.fitnessanalyzer.domain.physiology.load

object SessionRpeLoadCalculator {
    /** Session RPE must be a user-entered CR10 value collected with a defined prompt. */
    fun calculate(durationMinutes: Double, userReportedCr10: Double?): Double? {
        val rpe = userReportedCr10?.takeIf { it.isFinite() && it in 0.0..10.0 } ?: return null
        if (!durationMinutes.isFinite() || durationMinutes <= 0.0) return null
        return durationMinutes * rpe
    }
}
