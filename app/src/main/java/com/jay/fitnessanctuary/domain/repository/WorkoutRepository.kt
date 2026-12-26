package com.jay.fitnessanctuary.domain.repository

interface WorkoutRepository {
    suspend fun runLocalHealthConnectSync()
    suspend fun reprocessAndSaveAllWorkouts(force: Boolean = false)
}
