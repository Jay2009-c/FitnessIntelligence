package com.jay.fitnessanctuary.domain.model

data class PlannedWorkout(
    val dayOffset: Int, // 0 for today, 1 for tomorrow, etc.
    val workoutType: WorkoutType,
    val plannedDurationMinutes: Int,
    val expectedIntensity: Float // 0.0 to 1.0 (Intensity Factor)
)
