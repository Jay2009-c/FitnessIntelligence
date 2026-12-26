package com.jay.fitnessanalyzer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDao {
    @Query("UPDATE local_workouts SET sessionRpeCr10 = :rpe, rpeRecordedAtMillis = :recordedAtMillis, rpeProtocolVersion = 'CR10_v1' WHERE id = :sessionId")
    suspend fun updateSessionRpe(sessionId: String, rpe: Float, recordedAtMillis: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkouts(workouts: List<WorkoutSessionEntity>)

    @Query("SELECT * FROM local_workouts ORDER BY startTimeMillis DESC")
    fun readLocalDatabaseStream(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM local_workouts ORDER BY startTimeMillis ASC")
    suspend fun getAllWorkouts(): List<WorkoutSessionEntity>

    @Query("SELECT id FROM local_workouts")
    suspend fun getExistingWorkoutIds(): List<String>
}
