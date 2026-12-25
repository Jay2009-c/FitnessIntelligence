package com.jay.fitnessanalyzer.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        WorkoutSessionEntity::class,
        RawObservationEntity::class,
        SessionAnalysisEntity::class,
        MetricEstimateEntity::class,
        DailyStateEntity::class,
        PersonalBaselineEntity::class,
        ModelMetadataEntity::class,
        ProcessingStateEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FitnessDatabase : RoomDatabase() {
    abstract fun workoutDao(): WorkoutDao
    abstract fun fitnessAnalysisDao(): FitnessAnalysisDao

    companion object {
        @Volatile
        private var INSTANCE: FitnessDatabase? = null

        fun getDatabase(context: Context): FitnessDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    FitnessDatabase::class.java,
                    "local_fitness_cache_db"
                )
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7)
                .build()
                INSTANCE = instance
                instance
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS session_analysis (
                    sessionId TEXT NOT NULL PRIMARY KEY, algorithmVersion TEXT NOT NULL,
                    featureSchemaVersion TEXT NOT NULL, profileFingerprint TEXT NOT NULL,
                    analysisTimestampMillis INTEGER NOT NULL, status TEXT NOT NULL,
                    analysisPayload TEXT NOT NULL)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS raw_observations (
                    observationId TEXT NOT NULL PRIMARY KEY, userKey TEXT NOT NULL, metricKey TEXT NOT NULL,
                    valuePayload TEXT NOT NULL, unit TEXT NOT NULL, startTimeMillis INTEGER NOT NULL,
                    endTimeMillis INTEGER, sourcePackage TEXT, sourceRecordId TEXT, sourceDevice TEXT,
                    isEstimatedBySource INTEGER NOT NULL, sourceQuality TEXT NOT NULL,
                    importVersion INTEGER NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_raw_observations_metricKey ON raw_observations(metricKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_raw_observations_startTimeMillis ON raw_observations(startTimeMillis)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS metric_estimates (
                    estimateId TEXT NOT NULL PRIMARY KEY, ownerKey TEXT NOT NULL, metricKey TEXT NOT NULL,
                    value REAL, lowerBound REAL, upperBound REAL, unit TEXT NOT NULL, status TEXT NOT NULL,
                    methodId TEXT NOT NULL, methodVersion TEXT NOT NULL, evidencePayload TEXT NOT NULL,
                    qualityPayload TEXT NOT NULL, sufficiencyPayload TEXT NOT NULL,
                    uncertaintyPayload TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL,
                    inputFingerprint TEXT NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_metric_estimates_ownerKey ON metric_estimates(ownerKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_metric_estimates_metricKey ON metric_estimates(metricKey)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS daily_physiology_state (
                    dayKey TEXT NOT NULL PRIMARY KEY, timezoneId TEXT NOT NULL,
                    asOfTimestampMillis INTEGER NOT NULL, cardioLoadState REAL, externalLoadState REAL,
                    fitnessFatigueState TEXT NOT NULL, recoveryObservationState TEXT NOT NULL,
                    sourceCoverage REAL, algorithmVersion TEXT NOT NULL,
                    inputFingerprint TEXT NOT NULL)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS personal_baselines (
                    metricKey TEXT NOT NULL, modalityKey TEXT NOT NULL, baselineMean REAL,
                    baselineScale REAL, sampleCount INTEGER NOT NULL, firstObservationMillis INTEGER,
                    lastObservationMillis INTEGER, sourceCoverage REAL NOT NULL,
                    parameterVersion TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL,
                    PRIMARY KEY(metricKey, modalityKey))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS model_metadata (
                    modelId TEXT NOT NULL, modelVersion TEXT NOT NULL, modelSha256 TEXT NOT NULL,
                    inputSchemaVersion TEXT NOT NULL, outputSchemaVersion TEXT NOT NULL,
                    trainingDatasetVersion TEXT NOT NULL, targetDefinition TEXT NOT NULL,
                    referenceStandard TEXT NOT NULL, validationSummary TEXT NOT NULL,
                    enabled INTEGER NOT NULL, PRIMARY KEY(modelId, modelVersion))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS processing_state (
                    id INTEGER NOT NULL PRIMARY KEY, algorithmVersion TEXT NOT NULL,
                    profileFingerprint TEXT NOT NULL, featureSchemaVersion TEXT NOT NULL,
                    modelRegistryVersion TEXT NOT NULL, lastProcessedSourceTimestamp INTEGER,
                    lastSuccessfulProcessingTimestamp INTEGER, processingStatus TEXT NOT NULL)""")
                db.execSQL("INSERT OR IGNORE INTO processing_state VALUES (1, '6.0', '', '1', 'none', NULL, NULL, 'PENDING_REPROCESS')")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN hrvObservationTimeMillis INTEGER")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN hrvObservations TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN sleepStartTimeMillis INTEGER")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN sleepEndTimeMillis INTEGER")
                // v6 ingestion marked every observed Health Connect HRV value as estimated.
                db.execSQL("UPDATE local_workouts SET isHrvEstimated = 0 WHERE hrvRmssd IS NOT NULL")
                db.execSQL("ALTER TABLE raw_observations ADD COLUMN modalityKey TEXT NOT NULL DEFAULT 'unspecified'")
            }
        }
    }
}
