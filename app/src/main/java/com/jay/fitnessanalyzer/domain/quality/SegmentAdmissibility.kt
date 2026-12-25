package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.WorkoutSession

object SegmentAdmissibility {
    fun hasUsableHeartRate(session: WorkoutSession): Boolean = session.heartRateSamples.count { it.bpm in 25..240 } >= 2 && session.durationSeconds > 0
    fun hasObservedSleepDuration(session: WorkoutSession): Boolean = session.sleepHours?.let { it.isFinite() && it in 0f..24f } == true
    fun hasDirectHrv(session: WorkoutSession): Boolean = !session.isHrvEstimated && session.hrvRmssd?.let { it.isFinite() && it > 0f } == true
}
