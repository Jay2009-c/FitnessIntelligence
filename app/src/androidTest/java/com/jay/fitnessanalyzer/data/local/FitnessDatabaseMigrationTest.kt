package com.jay.fitnessanalyzer.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals

@RunWith(AndroidJUnit4::class)
class FitnessDatabaseMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), FitnessDatabase::class.java,
        emptyList(), FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun upgradeFromVersion7PreservesExistingWorkoutRowsAndCreatesProfileSnapshots() {
        val name = "migration-7-12"
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO local_workouts (id, sourcePackage, startTimeMillis, endTimeMillis, durationSeconds, workoutType, age, weightKg, heightCm, isMale, restingHeartRate, estimatedMaxHeartRate, averageHeartRate, peakHeartRate, caloriesKcal, distanceMeters, totalSteps, averagePaceMinPerKm, bestPaceMinPerKm, averageCadence, averageStrideLengthMeters, elevationGainedMeters, averagePowerWatts, maxPowerWatts, hrvRmssd, hrvObservations, hrvObservationTimeMillis, sleepHours, sleepStartTimeMillis, sleepEndTimeMillis, deepSleepPct, remSleepPct, isHrvEstimated, isRestingHrEstimated, ambientTempCelsius, heatIndex, sensorQuality, heartRateSamples, paceSamples, stepSamples, estimatedVo2Max, cooperVo2Max, uthVo2Max, acsmVo2Max, friendVo2Max, banisterTrimp, edwardsTrimp, luciaTrimp, trimpScore, tsbScore, strainScore, estimatedRecoveryHours, heartRateRecovery, readinessScore, estimatedRpe, aerobicEfficiency, efficiencyFactor, intensityFactor, mechanicalLoad, locomotionStress, mechanicalDensity, heartRateDriftPercent, aerobicLoad, anaerobicLoad, trainingEffectLabel, hrZoneDistribution, paceZoneDistribution, estimatedCarbsGrams, estimatedFatGrams, metabolicEfficiency, confidenceScore, hasMissingHeartRateData, hasGpsDropouts, containsOutlierData, notes) VALUES ('keep-me', NULL, 1, 2, 1, 'RUNNING', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '[]', NULL, NULL, NULL, NULL, NULL, NULL, 0, 0, NULL, NULL, 'UNKNOWN', '[]', '[]', '[]', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 0, 0, 0, NULL)")
        }
        helper.runMigrationsAndValidate(name, 12, true, *FitnessDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM local_workouts WHERE id = 'keep-me'").use { cursor -> cursor.moveToFirst(); assertEquals(1, cursor.getInt(0)) }
            db.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='profile_snapshots'").use { cursor -> cursor.moveToFirst(); assertEquals(1, cursor.getInt(0)) }
        }
    }
}
