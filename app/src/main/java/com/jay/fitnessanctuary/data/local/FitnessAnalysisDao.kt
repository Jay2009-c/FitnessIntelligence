package com.jay.fitnessanctuary.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FitnessAnalysisDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun saveProfileSnapshots(rows: List<ProfileSnapshotEntity>)

    @Query("SELECT * FROM profile_snapshots WHERE profileId = :profileId AND effectiveFromMillis <= :asOfMillis ORDER BY effectiveFromMillis DESC")
    suspend fun profileSnapshots(profileId: String, asOfMillis: Long): List<ProfileSnapshotEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSyncCoverage(rows: List<SyncCoverageEntity>)

    @Query("SELECT * FROM sync_coverage WHERE userKey = :userKey AND dayKey = :dayKey AND timezoneId = :timezoneId")
    suspend fun syncCoverageForDay(userKey: String, dayKey: String, timezoneId: String): List<SyncCoverageEntity>

    @Query("SELECT * FROM sync_coverage WHERE userKey = :userKey AND timezoneId = :timezoneId ORDER BY dayKey")
    suspend fun syncCoverage(userKey: String, timezoneId: String): List<SyncCoverageEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveHeartRateReference(value: HeartRateReferenceEntity)

    @Query("SELECT * FROM heart_rate_references WHERE userKey = :userKey AND measuredAtMillis <= :asOfMillis ORDER BY measuredAtMillis DESC LIMIT 1")
    suspend fun heartRateReference(userKey: String, asOfMillis: Long): HeartRateReferenceEntity?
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

    @Query("SELECT * FROM personal_baselines WHERE userKey = :userKey AND metricKey = :metricKey AND modalityKey = :modalityKey AND asOfTimestampMillis <= :asOfMillis ORDER BY asOfTimestampMillis DESC")
    suspend fun baselinesFor(userKey: String, metricKey: String, modalityKey: String, asOfMillis: Long): List<PersonalBaselineEntity>

    @Query("SELECT * FROM raw_observations WHERE userKey = :userKey AND startTimeMillis <= :asOfMillis ORDER BY startTimeMillis")
    suspend fun rawObservationsFor(userKey: String, asOfMillis: Long): List<RawObservationEntity>

    @Query("SELECT * FROM daily_physiology_state WHERE userKey = :userKey ORDER BY dayKey")
    suspend fun dailyStates(userKey: String): List<DailyStateEntity>

    @Query("SELECT * FROM daily_physiology_state WHERE userKey = :userKey ORDER BY dayKey")
    fun observeDailyStates(userKey: String): Flow<List<DailyStateEntity>>

    @Query("SELECT * FROM processing_state WHERE id = 1")
    suspend fun processingState(): ProcessingStateEntity?

    @Query("DELETE FROM session_analysis WHERE userKey = :userKey AND analysisTimestampMillis = :asOfMillis")
    suspend fun clearSessionAnalysis(userKey: String, asOfMillis: Long)

    @Query("DELETE FROM metric_estimates WHERE userKey = :userKey AND snapshotAsOfTimestampMillis = :asOfMillis")
    suspend fun clearMetricEstimates(userKey: String, asOfMillis: Long)

    @Query("DELETE FROM daily_physiology_state WHERE userKey = :userKey AND asOfTimestampMillis = :asOfMillis")
    suspend fun clearDailyStates(userKey: String, asOfMillis: Long)

    @Query("DELETE FROM raw_observations")
    suspend fun clearRawObservations()

    @Query("DELETE FROM personal_baselines WHERE userKey = :userKey")
    suspend fun clearBaselines(userKey: String)

    @Transaction
    suspend fun replaceSnapshot(
        observations: List<RawObservationEntity>,
        analyses: List<SessionAnalysisEntity>,
        estimates: List<MetricEstimateEntity>,
        states: List<DailyStateEntity>,
        baselines: List<PersonalBaselineEntity>,
        userKey: String = "local-profile",
        asOfMillis: Long = 0L,
    ) {
        clearSessionAnalysis(userKey, asOfMillis)
        clearMetricEstimates(userKey, asOfMillis)
        clearDailyStates(userKey, asOfMillis)
        insertRawObservations(observations)
        analyses.forEach { saveSessionAnalysis(it) }
        if (estimates.isNotEmpty()) saveMetricEstimates(estimates)
        if (states.isNotEmpty()) saveDailyStates(states)
        if (baselines.isNotEmpty()) saveBaselines(baselines)
    }
}
