package com.jay.fitnessanctuary.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class FitnessDatabaseMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), FitnessDatabase::class.java,
        emptyList(), FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun freshDatabaseCreatesVersion13AnalysisTables() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java).build()
        try {
            database.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
                val names = buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
                assertTrue(names.containsAll(setOf("raw_observations", "personal_baselines", "daily_physiology_state",
                    "heart_rate_references", "sync_coverage", "profile_snapshots")))
            }
        } finally { database.close() }
    }

    @Test fun upgradeFromVersion7PreservesExistingWorkoutRowsAndCreatesProfileSnapshots() {
        val name = "migration-7-13"
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO local_workouts (id, startTimeMillis, endTimeMillis, durationSeconds, workoutType, hrvObservations, isHrvEstimated, isRestingHrEstimated, sensorQuality, heartRateSamples, paceSamples, stepSamples, confidenceScore, hasMissingHeartRateData, hasGpsDropouts, containsOutlierData) VALUES ('keep-me', 1, 2, 1, 'RUNNING', '[]', 0, 0, 'UNKNOWN', '[]', '[]', '[]', 1, 0, 0, 0)")
        }
        helper.runMigrationsAndValidate(name, 13, true, *FitnessDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM local_workouts WHERE id = 'keep-me'").use { cursor -> cursor.moveToFirst(); assertEquals(1, cursor.getInt(0)) }
            db.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='profile_snapshots'").use { cursor -> cursor.moveToFirst(); assertEquals(1, cursor.getInt(0)) }
        }
    }

    @Test fun upgradeFromVersion5PreservesExistingWorkoutRowsThroughFullMigrationChain() {
        val name = "migration-5-13"
        helper.createDatabase(name, 5).use { db ->
            db.execSQL("INSERT INTO local_workouts (id, startTimeMillis, endTimeMillis, durationSeconds, workoutType, isHrvEstimated, isRestingHrEstimated, sensorQuality, heartRateSamples, paceSamples, stepSamples, confidenceScore, hasMissingHeartRateData, hasGpsDropouts, containsOutlierData) VALUES ('keep-v5', 1, 2, 1, 'RUNNING', 0, 0, 'UNKNOWN', '[]', '[]', '[]', 1, 0, 0, 0)")
        }
        helper.runMigrationsAndValidate(name, 13, true, *FitnessDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM local_workouts WHERE id = 'keep-v5'").use { cursor ->
                cursor.moveToFirst()
                assertEquals(1, cursor.getInt(0))
            }
        }
    }

    @Test fun upgradeFromVersion6PreservesCanonicalObservationRows() {
        val name = "migration-6-13"
        helper.createDatabase(name, 6).use { db ->
            db.execSQL("INSERT INTO raw_observations (observationId, userKey, metricKey, valuePayload, unit, startTimeMillis, endTimeMillis, sourcePackage, sourceRecordId, sourceDevice, isEstimatedBySource, sourceQuality, importVersion) VALUES ('obs-keep', 'local-profile', 'HRV_RMSSD', '42.0', 'ms', 1000, NULL, 'provider', 'record-1', NULL, 0, 'HIGH', 1)")
        }
        helper.runMigrationsAndValidate(name, 13, true, *FitnessDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT sourceRecordId, provenance, modalityKey FROM raw_observations WHERE observationId = 'obs-keep'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("record-1", cursor.getString(0))
                assertEquals("UNKNOWN", cursor.getString(1))
                assertEquals("unspecified", cursor.getString(2))
            }
        }
    }

    @Test fun replacingOneProfileDailySnapshotKeepsOtherProfileRows() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java).allowMainThreadQueries().build()
        try {
            val base = DailyStateEntity(dayKey = "2026-12-25", timezoneId = "Asia/Kolkata", loadChannel = "SESSION_RPE",
                modalityKey = "RUNNING", asOfTimestampMillis = 1, cardioLoadState = null, externalLoadState = null,
                fitnessFatigueState = "{}", recoveryObservationState = "NONE", sourceCoverage = null,
                algorithmVersion = "test", inputFingerprint = "test")
            database.fitnessAnalysisDao().saveDailyStates(listOf(base.copy(userKey = "a"), base.copy(userKey = "b")))
            database.fitnessAnalysisDao().replaceSnapshot(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), userKey = "a", asOfMillis = 1)
            assertEquals(0, database.fitnessAnalysisDao().dailyStates("a").size)
            assertEquals(1, database.fitnessAnalysisDao().dailyStates("b").size)
        } finally { database.close() }
    }
}
