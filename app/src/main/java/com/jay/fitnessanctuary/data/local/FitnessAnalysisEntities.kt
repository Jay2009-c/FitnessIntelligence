package com.jay.fitnessanctuary.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "raw_observations", indices = [Index("metricKey"), Index("startTimeMillis")])
data class RawObservationEntity(
    @PrimaryKey val observationId: String,
    val userKey: String,
    val metricKey: String,
    val modalityKey: String,
    val valuePayload: String,
    val unit: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long?,
    val sourcePackage: String?,
    val sourceRecordId: String?,
    val sourceDevice: String?,
    val isEstimatedBySource: Boolean,
    val sourceQuality: String,
    val importVersion: Int,
    val provenance: String = "UNKNOWN",
)

@Entity(tableName = "session_analysis", primaryKeys = ["userKey", "sessionId", "analysisTimestampMillis"])
data class SessionAnalysisEntity(
    val userKey: String = "local-profile",
    val sessionId: String,
    val algorithmVersion: String,
    val featureSchemaVersion: String,
    val profileFingerprint: String,
    val analysisTimestampMillis: Long,
    val status: String,
    val analysisPayload: String,
)

@Entity(tableName = "metric_estimates", indices = [Index("ownerKey"), Index("metricKey")])
data class MetricEstimateEntity(
    @PrimaryKey val estimateId: String,
    val ownerKey: String,
    val userKey: String = "local-profile",
    val metricKey: String,
    val value: Double?,
    val lowerBound: Double?,
    val upperBound: Double?,
    val unit: String,
    val status: String,
    val methodId: String,
    val methodVersion: String,
    val evidencePayload: String,
    val qualityPayload: String,
    val sufficiencyPayload: String,
    val uncertaintyPayload: String,
    val asOfTimestampMillis: Long,
    val inputFingerprint: String,
    val snapshotAsOfTimestampMillis: Long = 0L,
)

@Entity(tableName = "daily_physiology_state", primaryKeys = ["userKey", "dayKey", "timezoneId", "loadChannel", "modalityKey", "asOfTimestampMillis"])
data class DailyStateEntity(
    val userKey: String = "local-profile",
    val dayKey: String,
    val timezoneId: String,
    val loadChannel: String,
    val modalityKey: String,
    val asOfTimestampMillis: Long,
    val cardioLoadState: Double?,
    val externalLoadState: Double?,
    val fitnessFatigueState: String,
    val recoveryObservationState: String,
    val sourceCoverage: Double?,
    val algorithmVersion: String,
    val inputFingerprint: String,
    val dailyLoad: Double? = null,
    val atl7: Double? = null,
    val ctl28: Double? = null,
    val ctl42: Double? = null,
    val tsb: Double? = null,
    val acwr: Double? = null,
    val observationStatus: String = "UNKNOWN",
    val initializing: Boolean = true,
)

@Entity(tableName = "personal_baselines", primaryKeys = ["userKey", "metricKey", "modalityKey", "asOfTimestampMillis", "parameterVersion"])
data class PersonalBaselineEntity(
    val userKey: String,
    val metricKey: String,
    val modalityKey: String,
    val baselineMean: Double?,
    val baselineScale: Double?,
    val sampleCount: Int,
    val firstObservationMillis: Long?,
    val lastObservationMillis: Long?,
    val sourceCoverage: Double?,
    val parameterVersion: String,
    val asOfTimestampMillis: Long,
    val distinctDayCount: Int = 0,
    val windowDays: Int = 28,
)

@Entity(tableName = "model_metadata", primaryKeys = ["modelId", "modelVersion"])
data class ModelMetadataEntity(
    val modelId: String,
    val modelVersion: String,
    val modelSha256: String,
    val inputSchemaVersion: String,
    val outputSchemaVersion: String,
    val trainingDatasetVersion: String,
    val targetDefinition: String,
    val referenceStandard: String,
    val validationSummary: String,
    val enabled: Boolean,
)

@Entity(tableName = "processing_state")
data class ProcessingStateEntity(
    @PrimaryKey val id: Int = 1,
    val algorithmVersion: String,
    val profileFingerprint: String,
    val featureSchemaVersion: String,
    val modelRegistryVersion: String,
    val lastProcessedSourceTimestamp: Long?,
    val lastSuccessfulProcessingTimestamp: Long?,
    val processingStatus: String,
)

@Entity(tableName = "heart_rate_references", primaryKeys = ["userKey", "measuredAtMillis"])
data class HeartRateReferenceEntity(
    val userKey: String, val measuredAtMillis: Long, val restingHrBpm: Double?, val maxHrBpm: Double?,
    val restingHrSource: String?, val maxHrSource: String?, val verified: Boolean, val applicablePopulation: String?,
)

@Entity(tableName = "sync_coverage", primaryKeys = ["userKey", "dayKey", "timezoneId", "sourceKey"])
data class SyncCoverageEntity(
    val userKey: String, val dayKey: String, val timezoneId: String, val sourceKey: String,
    val status: String, val requestedStartMillis: Long, val requestedEndMillis: Long,
    val earliestReturnedMillis: Long?, val latestReturnedMillis: Long?, val recordCount: Int,
    val syncedAtMillis: Long,
)

@Entity(tableName = "profile_snapshots", primaryKeys = ["profileId", "version"])
data class ProfileSnapshotEntity(val profileId: String, val version: String, val effectiveFromMillis: Long,
    val age: Int?, val weightKg: Float?, val heightCm: Float?, val sexParameter: String?)
