package com.jay.fitnessanalyzer.domain.physiology.load

import com.jay.fitnessanalyzer.domain.model.WorkoutSession

object ExternalLoadCalculator {
    /** Returns observed distance in kilometres; it is volume, not tissue or mechanical load. */
    fun distanceKilometres(session: WorkoutSession): Double? = session.distanceMeters
        ?.takeIf { it.isFinite() && it >= 0f }?.div(1000.0)
}
