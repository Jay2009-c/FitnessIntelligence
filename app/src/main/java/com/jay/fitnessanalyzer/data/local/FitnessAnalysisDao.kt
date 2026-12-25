package com.jay.fitnessanalyzer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface FitnessAnalysisDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRawObservations(values: List<RawObservationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSessionAnalysis(value: SessionAnalysisEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMetricEstimates(values: List<MetricEstimateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDailyStates(values: List<DailyStateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBaselines(values: List<PersonalBaselineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveModelMetadata(values: List<ModelMetadataEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProcessingState(value: ProcessingStateEntity)

    @Query("SELECT * FROM metric_estimates WHERE ownerKey = :ownerKey ORDER BY metricKey")
    suspend fun estimatesFor(ownerKey: String): List<MetricEstimateEntity>

    @Query("SELECT * FROM daily_physiology_state ORDER BY dayKey")
    suspend fun dailyStates(): List<DailyStateEntity>

    @Query("SELECT * FROM processing_state WHERE id = 1")
    suspend fun processingState(): ProcessingStateEntity?
}
