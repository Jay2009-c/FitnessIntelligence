package com.jay.fitnessanalyzer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface FitnessAnalysisDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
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

    @Query("DELETE FROM session_analysis")
    suspend fun clearSessionAnalysis()

    @Query("DELETE FROM metric_estimates")
    suspend fun clearMetricEstimates()

    @Query("DELETE FROM daily_physiology_state")
    suspend fun clearDailyStates()

    @Query("DELETE FROM raw_observations")
    suspend fun clearRawObservations()

    @Query("DELETE FROM personal_baselines")
    suspend fun clearBaselines()

    @Transaction
    suspend fun replaceSnapshot(
        observations: List<RawObservationEntity>,
        analyses: List<SessionAnalysisEntity>,
        estimates: List<MetricEstimateEntity>,
        states: List<DailyStateEntity>,
        baselines: List<PersonalBaselineEntity>,
    ) {
        clearRawObservations()
        clearSessionAnalysis()
        clearMetricEstimates()
        clearDailyStates()
        clearBaselines()
        insertRawObservations(observations)
        analyses.forEach { saveSessionAnalysis(it) }
        if (estimates.isNotEmpty()) saveMetricEstimates(estimates)
        if (states.isNotEmpty()) saveDailyStates(states)
        if (baselines.isNotEmpty()) saveBaselines(baselines)
    }
}
