package com.jay.fitnessanalyzer.data.repository

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.local.WorkoutSessionEntity
import com.jay.fitnessanalyzer.domain.model.M4_RiskDay
import com.jay.fitnessanalyzer.domain.model.SensorQuality
import com.jay.fitnessanalyzer.domain.model.UserProfile
import com.jay.fitnessanalyzer.domain.model.WorkoutType
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase
import com.jay.fitnessanalyzer.domain.usecase.FitnessPredictionPipeline
import com.jay.fitnessanalyzer.domain.usecase.SessionPredictionInput
import com.jay.fitnessanalyzer.domain.usecase.SessionPredictionResult
import com.jay.fitnessanalyzer.domain.usecase.TrainingIntelligenceEngine
import com.jay.fitnessanalyzer.domain.usecase.TrendPredictionInput
import com.jay.fitnessanalyzer.domain.usecase.TrendPredictionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WorkoutRepositoryReprocessTest {

    private lateinit var userPreferences: UserPreferences
    private lateinit var fakeDao: FakeWorkoutDao
    private lateinit var fakePipeline: FitnessPredictionPipeline
    private lateinit var calculateUseCase: CalculateAdvancedMetricsUseCase
    private lateinit var repository: WorkoutRepositoryImpl

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any>()

        override fun getAll(): Map<String, *> = values
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = values[key] as? Set<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class EditorImpl : SharedPreferences.Editor {
            override fun putString(key: String, value: String?): SharedPreferences.Editor { value?.let { values[key] = it } ?: values.remove(key); return this }
            override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor { values?.let { this@InMemorySharedPreferences.values[key] = it } ?: this@InMemorySharedPreferences.values.remove(key); return this }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor { values[key] = value; return this }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor { values[key] = value; return this }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor { values[key] = value; return this }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor { values[key] = value; return this }
            override fun remove(key: String): SharedPreferences.Editor { values.remove(key); return this }
            override fun clear(): SharedPreferences.Editor { values.clear(); return this }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
    }

    private class FakeWorkoutDao : WorkoutDao {
        private val db = mutableMapOf<String, WorkoutSessionEntity>()
        private val _stream = MutableStateFlow<List<WorkoutSessionEntity>>(emptyList())

        override suspend fun insertWorkouts(workouts: List<WorkoutSessionEntity>) {
            workouts.forEach { db[it.id] = it }
            _stream.value = db.values.sortedByDescending { it.startTimeMillis }
        }

        override fun readLocalDatabaseStream(): Flow<List<WorkoutSessionEntity>> = _stream

        override suspend fun getAllWorkouts(): List<WorkoutSessionEntity> {
            return db.values.sortedBy { it.startTimeMillis }
        }

        override suspend fun getExistingWorkoutIds(): List<String> {
            return db.keys.toList()
        }

        override suspend fun updateSessionRpe(sessionId: String, rpe: Float, recordedAtMillis: Long) {
            db[sessionId]?.let { db[sessionId] = it.copy(sessionRpeCr10 = rpe, rpeRecordedAtMillis = recordedAtMillis, rpeProtocolVersion = "CR10_v1") }
            _stream.value = db.values.sortedByDescending { it.startTimeMillis }
        }
    }

    @Before
    fun setUp() {
        val inMemoryPrefs = InMemorySharedPreferences()
        val mockContext = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = inMemoryPrefs
        }

        userPreferences = UserPreferences(mockContext)
        fakeDao = FakeWorkoutDao()

        fakePipeline = object : FitnessPredictionPipeline {
            override fun predictSession(input: SessionPredictionInput): SessionPredictionResult {
                return SessionPredictionResult(
                    refinedTrimp = input.baseTrimp,
                    vo2EstimateRelative = 42f,
                    recoveryHours = 12f
                )
            }

            override fun predictTrends(input: TrendPredictionInput): TrendPredictionResult {
                return TrendPredictionResult(
                    trimpRefined = input.latestSession.trimpScore ?: 0f,
                    vo2Refined = 42f,
                    recoveryHours = 12f,
                    riskProbability = 0.05f,
                    forecastTrimp3d = floatArrayOf(50f, 50f, 50f),
                    readinessScore = 90f
                )
            }

            override fun predictRiskFromSequence(rawSequence: List<M4_RiskDay>): Float = 0.05f
            override fun close() = Unit
        }

        calculateUseCase = CalculateAdvancedMetricsUseCase(fakePipeline, TrainingIntelligenceEngine())
        repository = WorkoutRepositoryImpl(mockContext, fakeDao, userPreferences, calculateUseCase)
    }

    @Test
    fun userPreferences_doesNotTreatProfileEditsAsHistoricalDataChanges() {
        // Initial state with profile saved
        userPreferences.saveUserProfile(UserProfile(age = 30, weightKg = 70f, heightCm = 175f, isMale = true))
        assertTrue(userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION))

        // Mark reprocessed
        userPreferences.markReprocessed(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
        assertFalse(userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION))

        // Higher algorithm version requires reprocessing
        assertTrue(userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION + 1))

        // Profile changes are event-time inputs for future imports, not a reason to rewrite history.
        userPreferences.saveUserProfile(UserProfile(age = 31, weightKg = 72f, heightCm = 175f, isMale = true))
        assertFalse(userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION))
    }

    @Test
    fun reprocessAndSaveAllWorkouts_preservesHistoricalProfileAndClearsUnsupportedScores() = runBlocking {
        userPreferences.saveUserProfile(UserProfile(age = 30, weightKg = 70f, heightCm = 175f, isMale = true))

        val start = 1_700_000_000_000L
        val initialEntity = WorkoutSessionEntity(
            id = "w1",
            sourcePackage = "test.pkg",
            startTimeMillis = start,
            endTimeMillis = start + 3600_000L,
            durationSeconds = 3600,
            workoutType = WorkoutType.RUNNING,
            age = 20, // Stale age in DB
            weightKg = 60f, // Stale weight
            heightCm = 170f,
            isMale = true,
            restingHeartRate = 60,
            estimatedMaxHeartRate = 190,
            averageHeartRate = 150f,
            peakHeartRate = 170,
            caloriesKcal = 500f,
            distanceMeters = 10000f,
            totalSteps = 10000,
            averagePaceMinPerKm = 6f,
            bestPaceMinPerKm = 5f,
            averageCadence = 160f,
            averageStrideLengthMeters = 1f,
            elevationGainedMeters = 50f,
            averagePowerWatts = 200f,
            maxPowerWatts = 250f,
            hrvRmssd = 45f,
            sleepHours = 8f,
            deepSleepPct = 0.2f,
            remSleepPct = 0.2f,
            isHrvEstimated = false,
            isRestingHrEstimated = false,
            ambientTempCelsius = 20f,
            heatIndex = 20f,
            sensorQuality = SensorQuality.EXCELLENT,
            heartRateSamples = emptyList(),
            paceSamples = emptyList(),
            stepSamples = emptyList(),
            estimatedVo2Max = 0f,
            cooperVo2Max = null,
            uthVo2Max = null,
            acsmVo2Max = null,
            friendVo2Max = null,
            banisterTrimp = 0f,
            edwardsTrimp = 0f,
            luciaTrimp = 0f,
            trimpScore = 0f,
            tsbScore = 0f,
            strainScore = 0f,
            estimatedRecoveryHours = 0,
            heartRateRecovery = null,
            readinessScore = 0f,
            estimatedRpe = null,
            aerobicEfficiency = null,
            efficiencyFactor = null,
            intensityFactor = null,
            mechanicalLoad = null,
            locomotionStress = null,
            mechanicalDensity = null,
            heartRateDriftPercent = null,
            aerobicLoad = null,
            anaerobicLoad = null,
            trainingEffectLabel = null,
            hrZoneDistribution = null,
            paceZoneDistribution = null,
            estimatedCarbsGrams = null,
            estimatedFatGrams = null,
            metabolicEfficiency = null,
            confidenceScore = 1f,
            hasMissingHeartRateData = false,
            hasGpsDropouts = false,
            containsOutlierData = false,
            notes = "Test"
        )

        fakeDao.insertWorkouts(listOf(initialEntity))

        // Force reprocessing of all workouts in DAO
        repository.reprocessAndSaveAllWorkouts(force = true)

        val reprocessedWorkouts = fakeDao.getAllWorkouts()
        assertEquals(1, reprocessedWorkouts.size)
        val updated = reprocessedWorkouts.first()

        // Event-time profile data remains untouched and unsupported scores are removed.
        assertEquals(20, updated.age)
        assertEquals(60f, updated.weightKg)
        assertEquals(190, updated.estimatedMaxHeartRate)
        assertEquals(null, updated.estimatedVo2Max)
        assertEquals(null, updated.estimatedRecoveryHours)
        assertEquals(null, updated.readinessScore)
        assertFalse(userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION))
    }
}
