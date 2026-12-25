package com.jay.fitnessanalyzer.data.local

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
)

@Entity(tableName = "session_analysis")
data class SessionAnalysisEntity(
    @PrimaryKey val sessionId: String,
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
)

@Entity(tableName = "daily_physiology_state")
data class DailyStateEntity(
    @PrimaryKey val dayKey: String,
    val timezoneId: String,
    val asOfTimestampMillis: Long,
    val cardioLoadState: Double?,
    val externalLoadState: Double?,
    val fitnessFatigueState: String,
    val recoveryObservationState: String,
    val sourceCoverage: Double?,
    val algorithmVersion: String,
    val inputFingerprint: String,
)

@Entity(tableName = "personal_baselines", primaryKeys = ["metricKey", "modalityKey"])
data class PersonalBaselineEntity(
    val metricKey: String,
    val modalityKey: String,
    val baselineMean: Double?,
    val baselineScale: Double?,
    val sampleCount: Int,
    val firstObservationMillis: Long?,
    val lastObservationMillis: Long?,
    val sourceCoverage: Double,
    val parameterVersion: String,
    val asOfTimestampMillis: Long,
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
