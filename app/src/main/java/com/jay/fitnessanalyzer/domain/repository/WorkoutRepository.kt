package com.jay.fitnessanalyzer.domain.repository

interface WorkoutRepository {
    suspend fun runLocalHealthConnectSync()
    suspend fun reprocessAndSaveAllWorkouts(force: Boolean = false)
}
