package com.jay.fitnessanctuary.data.local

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
        HeartRateReferenceEntity::class,
        SyncCoverageEntity::class,
        ProfileSnapshotEntity::class,
    ],
    version = 13,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FitnessDatabase : RoomDatabase() {
    abstract fun workoutDao(): WorkoutDao
    abstract fun fitnessAnalysisDao(): FitnessAnalysisDao

    companion object {
        val ALL_MIGRATIONS: Array<Migration> get() = arrayOf(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
        @Volatile
        private var INSTANCE: FitnessDatabase? = null

        fun getDatabase(context: Context): FitnessDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    FitnessDatabase::class.java,
                    "local_fitness_cache_db"
                )
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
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
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE raw_observations ADD COLUMN provenance TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN restingHeartRateObservationTimeMillis INTEGER")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN restingHeartRateSourceRecordId TEXT")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN sessionRpeCr10 REAL")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN rpeRecordedAtMillis INTEGER")
                db.execSQL("ALTER TABLE local_workouts ADD COLUMN rpeProtocolVersion TEXT")
                db.execSQL("CREATE TABLE heart_rate_references (userKey TEXT NOT NULL, measuredAtMillis INTEGER NOT NULL, restingHrBpm REAL, maxHrBpm REAL, restingHrSource TEXT, maxHrSource TEXT, verified INTEGER NOT NULL, applicablePopulation TEXT, PRIMARY KEY(userKey, measuredAtMillis))")
                db.execSQL("ALTER TABLE personal_baselines RENAME TO personal_baselines_v7")
                db.execSQL("""CREATE TABLE personal_baselines (userKey TEXT NOT NULL, metricKey TEXT NOT NULL, modalityKey TEXT NOT NULL, baselineMean REAL, baselineScale REAL, sampleCount INTEGER NOT NULL, firstObservationMillis INTEGER, lastObservationMillis INTEGER, sourceCoverage REAL, parameterVersion TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL, distinctDayCount INTEGER NOT NULL, windowDays INTEGER NOT NULL, PRIMARY KEY(userKey, metricKey, modalityKey, asOfTimestampMillis, parameterVersion))""")
                db.execSQL("INSERT INTO personal_baselines SELECT 'default', metricKey, modalityKey, baselineMean, baselineScale, sampleCount, firstObservationMillis, lastObservationMillis, NULL, parameterVersion, asOfTimestampMillis, 0, 28 FROM personal_baselines_v7")
                db.execSQL("DROP TABLE personal_baselines_v7")
            }
        }
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_physiology_state RENAME TO daily_physiology_state_v8")
                db.execSQL("""CREATE TABLE daily_physiology_state (dayKey TEXT NOT NULL, timezoneId TEXT NOT NULL, loadChannel TEXT NOT NULL, modalityKey TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL, cardioLoadState REAL, externalLoadState REAL, fitnessFatigueState TEXT NOT NULL, recoveryObservationState TEXT NOT NULL, sourceCoverage REAL, algorithmVersion TEXT NOT NULL, inputFingerprint TEXT NOT NULL, dailyLoad REAL, atl7 REAL, ctl28 REAL, ctl42 REAL, tsb REAL, acwr REAL, observationStatus TEXT NOT NULL, initializing INTEGER NOT NULL, PRIMARY KEY(dayKey, timezoneId, loadChannel, modalityKey))""")
                db.execSQL("INSERT INTO daily_physiology_state(dayKey, timezoneId, loadChannel, modalityKey, asOfTimestampMillis, cardioLoadState, externalLoadState, fitnessFatigueState, recoveryObservationState, sourceCoverage, algorithmVersion, inputFingerprint, observationStatus) SELECT dayKey, timezoneId, 'LEGACY_UNCLASSIFIED', 'unspecified', asOfTimestampMillis, cardioLoadState, externalLoadState, fitnessFatigueState, recoveryObservationState, sourceCoverage, algorithmVersion, inputFingerprint, 'UNKNOWN' FROM daily_physiology_state_v8")
                db.execSQL("DROP TABLE daily_physiology_state_v8")
            }
        }
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE sync_coverage (userKey TEXT NOT NULL, dayKey TEXT NOT NULL, timezoneId TEXT NOT NULL, sourceKey TEXT NOT NULL, status TEXT NOT NULL, requestedStartMillis INTEGER NOT NULL, requestedEndMillis INTEGER NOT NULL, earliestReturnedMillis INTEGER, latestReturnedMillis INTEGER, recordCount INTEGER NOT NULL, syncedAtMillis INTEGER NOT NULL, PRIMARY KEY(userKey, dayKey, timezoneId, sourceKey))")
            }
        }
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE session_analysis ADD COLUMN userKey TEXT NOT NULL DEFAULT 'local-profile'")
                db.execSQL("ALTER TABLE metric_estimates ADD COLUMN userKey TEXT NOT NULL DEFAULT 'local-profile'")
                db.execSQL("ALTER TABLE daily_physiology_state RENAME TO daily_physiology_state_v10")
                db.execSQL("""CREATE TABLE daily_physiology_state (userKey TEXT NOT NULL, dayKey TEXT NOT NULL, timezoneId TEXT NOT NULL, loadChannel TEXT NOT NULL, modalityKey TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL, cardioLoadState REAL, externalLoadState REAL, fitnessFatigueState TEXT NOT NULL, recoveryObservationState TEXT NOT NULL, sourceCoverage REAL, algorithmVersion TEXT NOT NULL, inputFingerprint TEXT NOT NULL, dailyLoad REAL, atl7 REAL, ctl28 REAL, ctl42 REAL, tsb REAL, acwr REAL, observationStatus TEXT NOT NULL, initializing INTEGER NOT NULL, PRIMARY KEY(userKey, dayKey, timezoneId, loadChannel, modalityKey))""")
                db.execSQL("INSERT INTO daily_physiology_state SELECT 'local-profile', dayKey, timezoneId, loadChannel, modalityKey, asOfTimestampMillis, cardioLoadState, externalLoadState, fitnessFatigueState, recoveryObservationState, sourceCoverage, algorithmVersion, inputFingerprint, dailyLoad, atl7, ctl28, ctl42, tsb, acwr, observationStatus, initializing FROM daily_physiology_state_v10")
                db.execSQL("DROP TABLE daily_physiology_state_v10")
            }
        }
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE profile_snapshots (profileId TEXT NOT NULL, version TEXT NOT NULL, effectiveFromMillis INTEGER NOT NULL, age INTEGER, weightKg REAL, heightCm REAL, sexParameter TEXT, PRIMARY KEY(profileId, version))")
            }
        }
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE metric_estimates ADD COLUMN snapshotAsOfTimestampMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE session_analysis RENAME TO session_analysis_v12")
                db.execSQL("CREATE TABLE session_analysis (userKey TEXT NOT NULL, sessionId TEXT NOT NULL, algorithmVersion TEXT NOT NULL, featureSchemaVersion TEXT NOT NULL, profileFingerprint TEXT NOT NULL, analysisTimestampMillis INTEGER NOT NULL, status TEXT NOT NULL, analysisPayload TEXT NOT NULL, PRIMARY KEY(userKey, sessionId, analysisTimestampMillis))")
                db.execSQL("INSERT INTO session_analysis SELECT userKey, sessionId, algorithmVersion, featureSchemaVersion, profileFingerprint, analysisTimestampMillis, status, analysisPayload FROM session_analysis_v12")
                db.execSQL("DROP TABLE session_analysis_v12")
                db.execSQL("ALTER TABLE daily_physiology_state RENAME TO daily_physiology_state_v12")
                db.execSQL("CREATE TABLE daily_physiology_state (userKey TEXT NOT NULL, dayKey TEXT NOT NULL, timezoneId TEXT NOT NULL, loadChannel TEXT NOT NULL, modalityKey TEXT NOT NULL, asOfTimestampMillis INTEGER NOT NULL, cardioLoadState REAL, externalLoadState REAL, fitnessFatigueState TEXT NOT NULL, recoveryObservationState TEXT NOT NULL, sourceCoverage REAL, algorithmVersion TEXT NOT NULL, inputFingerprint TEXT NOT NULL, dailyLoad REAL, atl7 REAL, ctl28 REAL, ctl42 REAL, tsb REAL, acwr REAL, observationStatus TEXT NOT NULL, initializing INTEGER NOT NULL, PRIMARY KEY(userKey, dayKey, timezoneId, loadChannel, modalityKey, asOfTimestampMillis))")
                db.execSQL("INSERT INTO daily_physiology_state SELECT userKey, dayKey, timezoneId, loadChannel, modalityKey, asOfTimestampMillis, cardioLoadState, externalLoadState, fitnessFatigueState, recoveryObservationState, sourceCoverage, algorithmVersion, inputFingerprint, dailyLoad, atl7, ctl28, ctl42, tsb, acwr, observationStatus, initializing FROM daily_physiology_state_v12")
                db.execSQL("DROP TABLE daily_physiology_state_v12")
            }
        }
    }
}
