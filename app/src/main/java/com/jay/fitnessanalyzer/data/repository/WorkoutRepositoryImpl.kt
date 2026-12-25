package com.jay.fitnessanalyzer.data.repository

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.FitnessAnalysisDao
import com.jay.fitnessanalyzer.data.local.ProcessingStateEntity
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.local.WorkoutSessionEntity
import com.jay.fitnessanalyzer.data.local.toDomain
import com.jay.fitnessanalyzer.data.local.toEntity
import com.jay.fitnessanalyzer.domain.model.*
import com.jay.fitnessanalyzer.domain.repository.WorkoutRepository
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase
import com.jay.fitnessanalyzer.domain.usecase.AnalyzeTrainingStateUseCase
import com.jay.fitnessanalyzer.domain.usecase.TrainingDataUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.supervisorScope
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.security.MessageDigest

class WorkoutRepositoryImpl(
    private val context: Context,
    private val workoutDao: WorkoutDao,
    private val userPreferences: UserPreferences,
    private val calculateUseCase: CalculateAdvancedMetricsUseCase,
    private val fitnessAnalysisDao: FitnessAnalysisDao? = null,
    private val fitnessAnalysisRepository: FitnessAnalysisRepository? = null,
    private val analyzeTrainingStateUseCase: AnalyzeTrainingStateUseCase = AnalyzeTrainingStateUseCase(),
    private val requestedHistoryDays: Long = DEFAULT_HISTORY_DAYS,
) : WorkoutRepository {
    init { require(requestedHistoryDays > 0L) { "requestedHistoryDays must be positive" } }

    data class AvailableHistory(val requestedDays: Long, val earliestReturnedMillis: Long?, val recordCount: Int)

    suspend fun availableHistory(): AvailableHistory {
        val rows = workoutDao.getAllWorkouts()
        return AvailableHistory(requestedHistoryDays, rows.minOfOrNull { it.startTimeMillis }, rows.size)
    }

    suspend fun isReprocessRequired(): Boolean {
        val version = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION.toString()
        val persisted = fitnessAnalysisDao?.processingState()
        return if (persisted != null) {
            persisted.algorithmVersion != version || persisted.processingStatus !in setOf("COMPLETED", "COMPLETED_EMPTY")
        } else userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
    }
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    private val _summaryState = MutableStateFlow<WorkoutSummaryState>(WorkoutSummaryState.Idle)

    override suspend fun reprocessAndSaveAllWorkouts(force: Boolean) {
        val currentVersion = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION
        if (!force && !isReprocessRequired()) {
            return
        }

        try {
            fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                algorithmVersion = currentVersion.toString(), profileFingerprint = "pending",
                featureSchemaVersion = "1", modelRegistryVersion = "none",
                lastProcessedSourceTimestamp = null, lastSuccessfulProcessingTimestamp = null,
                processingStatus = "PROCESSING",
            ))
            val existingEntities = workoutDao.getAllWorkouts()
            if (existingEntities.isEmpty()) {
                userPreferences.markReprocessed(currentVersion)
                fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                    algorithmVersion = currentVersion.toString(), profileFingerprint = profileFingerprint(emptyList()),
                    featureSchemaVersion = "1", modelRegistryVersion = "none",
                    lastProcessedSourceTimestamp = null, lastSuccessfulProcessingTimestamp = System.currentTimeMillis(),
                    processingStatus = "COMPLETED_EMPTY",
                ))
                return
            }

            // Keep the profile snapshot attached when the source session was imported.
            val updatedEntities = existingEntities.sortedBy { it.startTimeMillis }

            val domainSessions = updatedEntities.map { it.toDomain() }
            val reprocessedDomain = calculateUseCase.execute(domainSessions)
            val reprocessedEntities = reprocessedDomain.map { it.toEntity() }

            workoutDao.insertWorkouts(reprocessedEntities)
            val snapshot = analyzeTrainingStateUseCase.analyze(
                reprocessedDomain, reprocessedDomain.maxOfOrNull { it.endTimeMillis } ?: System.currentTimeMillis())
            fitnessAnalysisRepository?.save(snapshot, reprocessedDomain)
            userPreferences.markReprocessed(currentVersion)
            fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                algorithmVersion = currentVersion.toString(), profileFingerprint = profileFingerprint(reprocessedEntities),
                featureSchemaVersion = "1", modelRegistryVersion = "none",
                lastProcessedSourceTimestamp = reprocessedEntities.maxOfOrNull { it.endTimeMillis },
                lastSuccessfulProcessingTimestamp = System.currentTimeMillis(), processingStatus = "COMPLETED",
            ))
            safeLogD("WorkoutRepository", "Successfully reprocessed and saved ${reprocessedEntities.size} workouts with algorithm version $currentVersion")
        } catch (e: Exception) {
            fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                algorithmVersion = currentVersion.toString(), profileFingerprint = "unknown",
                featureSchemaVersion = "1", modelRegistryVersion = "none",
                lastProcessedSourceTimestamp = null, lastSuccessfulProcessingTimestamp = null,
                processingStatus = "FAILED",
            ))
            safeLogE("WorkoutRepository", "Failed to reprocess workouts", e)
        }
    }

    private fun profileFingerprint(rows: List<WorkoutSessionEntity>): String {
        val source = rows.map { "${it.age}:${it.weightKg}:${it.heightCm}:${it.isMale}" }.distinct().sorted().joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    override suspend fun runLocalHealthConnectSync() = supervisorScope {
        val isReprocessNeeded = isReprocessRequired()
        try {
            val exerciseRecords = mutableListOf<ExerciseSessionRecord>()
            var pageToken: String? = null
            val timeFilter = TimeRangeFilter.after(Instant.now().minus(requestedHistoryDays, ChronoUnit.DAYS))
            do {
                val exerciseRequest = ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = timeFilter,
                    pageToken = pageToken
                )
                val exerciseResponse = client.readRecords(exerciseRequest)
                exerciseRecords.addAll(exerciseResponse.records)
                pageToken = exerciseResponse.pageToken
            } while (pageToken != null)

            // Fetch sleep and HRV records over the same requested history window.
            val allSleepRecords = mutableListOf<SleepSessionRecord>()
            var sleepToken: String? = null
            do {
                val sleepRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = timeFilter,
                        pageToken = sleepToken
                    )
                )
                allSleepRecords.addAll(sleepRes.records)
                sleepToken = sleepRes.pageToken
            } while (sleepToken != null)

            val allHrvRecords = mutableListOf<HeartRateVariabilityRmssdRecord>()
            var hrvToken: String? = null
            do {
                val hrvRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = timeFilter,
                        pageToken = hrvToken
                    )
                )
                allHrvRecords.addAll(hrvRes.records)
                hrvToken = hrvRes.pageToken
            } while (hrvToken != null)

            val allRhrRecords = mutableListOf<RestingHeartRateRecord>()
            var rhrToken: String? = null
            do {
                val rhrRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = RestingHeartRateRecord::class,
                        timeRangeFilter = timeFilter,
                        pageToken = rhrToken
                    )
                )
                allRhrRecords.addAll(rhrRes.records)
                rhrToken = rhrRes.pageToken
            } while (rhrToken != null)

            val allStepsRecords = mutableListOf<StepsRecord>()
            var bgStepsToken: String? = null
            do {
                val stepsRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = StepsRecord::class,
                        timeRangeFilter = timeFilter,
                        pageToken = bgStepsToken
                    )
                )
                allStepsRecords.addAll(stepsRes.records)
                bgStepsToken = stepsRes.pageToken
            } while (bgStepsToken != null)

            val allDailyHrRecords = mutableListOf<HeartRateRecord>()
            var bgHrToken: String? = null
            do {
                val hrRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = timeFilter,
                        pageToken = bgHrToken
                    )
                )
                allDailyHrRecords.addAll(hrRes.records)
                bgHrToken = hrRes.pageToken
            } while (bgHrToken != null)

            val existingEntities = try {
                workoutDao.getAllWorkouts()
            } catch (_: Exception) {
                emptyList()
            }
            val entitiesMap = existingEntities.associateBy { it.id }.toMutableMap()

            if (exerciseRecords.isEmpty() && allSleepRecords.isEmpty()) {
                if (isReprocessNeeded) {
                    reprocessAndSaveAllWorkouts(force = true)
                }
                return@supervisorScope
            }

            val targetExerciseRecords = if (isReprocessNeeded) {
                exerciseRecords
            } else {
                exerciseRecords.filter { it.metadata.id !in entitiesMap.keys }
            }

            val profile = userPreferences.getUserProfile()
            val age = profile.age
            val profileWeight = profile.weightKg
            val profileHeight = profile.heightCm
            val profileIsMale = profile.isMale

            val entities = mutableListOf<WorkoutSessionEntity>()

            // Process workout records
            for (chunk in targetExerciseRecords.chunked(4)) {
                val chunkEntities = chunk.map { workout ->
                    async {
                        try {
                            // 1. Heart Rate Task with boundary padding and full pagination
                            val hrTask = async {
                                val records = mutableListOf<HeartRateRecord>()
                                var hrPageToken: String? = null
                                val hrFilter = TimeRangeFilter.between(
                                    workout.startTime.minus(1, ChronoUnit.MINUTES),
                                    workout.endTime.plus(1, ChronoUnit.MINUTES)
                                )
                                do {
                                    val res = client.readRecords(
                                        ReadRecordsRequest(
                                            HeartRateRecord::class,
                                            hrFilter,
                                            pageToken = hrPageToken
                                        )
                                    )
                                    records.addAll(res.records)
                                    hrPageToken = res.pageToken
                                } while (hrPageToken != null)
                                records
                            }

                            // 2. Steps Task with interval overlap window
                            val stepsTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        StepsRecord::class,
                                        TimeRangeFilter.between(workout.startTime.minus(1, ChronoUnit.HOURS), workout.endTime.plus(1, ChronoUnit.HOURS))
                                    )
                                )
                            }

                            // 3. Distance Task with interval overlap window
                            val distTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        DistanceRecord::class,
                                        TimeRangeFilter.between(workout.startTime.minus(1, ChronoUnit.HOURS), workout.endTime.plus(1, ChronoUnit.HOURS))
                                    )
                                )
                            }

                            // 4. Active Calories Task
                            val activeCalTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        ActiveCaloriesBurnedRecord::class,
                                        TimeRangeFilter.between(workout.startTime, workout.endTime)
                                    )
                                )
                            }

                            // 5. Speed Task for Pace Samples
                            val speedTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        SpeedRecord::class,
                                        TimeRangeFilter.between(workout.startTime, workout.endTime)
                                    )
                                )
                            }

                            // 6. HRV Task (including preceding 24h baseline if not recorded during workout)
                            val hrvTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        HeartRateVariabilityRmssdRecord::class,
                                        TimeRangeFilter.between(workout.startTime.minus(24, ChronoUnit.HOURS), workout.endTime)
                                    )
                                )
                            }

                            // 7. Sleep Task
                            val sleepTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        SleepSessionRecord::class,
                                        TimeRangeFilter.between(workout.startTime.minus(24, ChronoUnit.HOURS), workout.endTime)
                                    )
                                )
                            }

                            // 8. Health Connect Aggregate Request
                            val agg = client.aggregate(
                                AggregateRequest(
                                    metrics = setOf(
                                        DistanceRecord.DISTANCE_TOTAL,
                                        HeartRateRecord.BPM_AVG,
                                        HeartRateRecord.BPM_MAX,
                                        TotalCaloriesBurnedRecord.ENERGY_TOTAL,
                                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                                        StepsRecord.COUNT_TOTAL,
                                        ElevationGainedRecord.ELEVATION_GAINED_TOTAL,
                                        PowerRecord.POWER_AVG
                                    ),
                                    timeRangeFilter = TimeRangeFilter.between(workout.startTime, workout.endTime)
                                )
                            )

                            // Await HR records and prioritize session-wide exercise stream (>=70% workout duration) & high-frequency stream over overlapping 1-min background blocks
                            val hrRecords = hrTask.await()
                            val workoutStartMs = workout.startTime.toEpochMilli()
                            val workoutEndMs = workout.endTime.toEpochMilli()
                            val workoutDurationSec = Duration.between(workout.startTime, workout.endTime).seconds.coerceAtLeast(1)

                            val hrSamples = WorkoutHeartRateProcessor.mergeWorkoutHeartRateSamples(
                                seriesList = hrRecords.map { record ->
                                    val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                    val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime
                                    val overlapSec = if (overlapEnd.isAfter(overlapStart)) Duration.between(overlapStart, overlapEnd).seconds else 0L
                                    val isSessionWide = overlapSec >= (workoutDurationSec * 0.70).toLong()

                                    RawHeartRateSeries(
                                        sourcePackage = record.metadata.dataOrigin.packageName,
                                        startTimeMillis = record.startTime.toEpochMilli(),
                                        endTimeMillis = record.endTime.toEpochMilli(),
                                        samples = record.samples.map { sample ->
                                            HeartRateSample(sample.time.toEpochMilli(), sample.beatsPerMinute.toInt())
                                        },
                                        isSessionWide = isSessionWide
                                    )
                                },
                                workoutStartMillis = workoutStartMs,
                                workoutEndMillis = workoutEndMs,
                                preferredPackage = workout.metadata.dataOrigin.packageName
                            )

                            // Preserve source step records and provider aggregate without scaling partial intervals.
                            val stepsRes = stepsTask.await()
                            val stepSamplesList = mutableListOf<StepSample>()

                            for (record in stepsRes.records) {
                                val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime

                                if (overlapEnd.isAfter(overlapStart)) {
                                    stepSamplesList.add(StepSample(record.startTime.toEpochMilli(), record.count.toInt()))
                                }
                            }

                            // Keep distance provider-owned: only a session-wide record or aggregate is eligible.
                            val distRes = distTask.await()
                            var sessionWideDist = 0.0
                            for (record in distRes.records) {
                                val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime

                                if (overlapEnd.isAfter(overlapStart)) {
                                    val overlapSec = Duration.between(overlapStart, overlapEnd).seconds

                                    if (overlapSec >= (workoutDurationSec * 0.70).toLong()) {
                                        if (record.distance.inMeters > sessionWideDist) {
                                            sessionWideDist = record.distance.inMeters
                                        }
                                    }
                                }
                            }

                            // Await Active Calories fallback and evaluate session-wide records vs short interval records
                            val activeCalRes = activeCalTask.await()
                            var sessionWideActiveCal = 0.0
                            var rawActiveCalSum = 0.0

                            for (record in activeCalRes.records) {
                                val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime
                                if (overlapEnd.isAfter(overlapStart)) {
                                    val recordSec = Duration.between(record.startTime, record.endTime).seconds.coerceAtLeast(1)
                                    val overlapSec = Duration.between(overlapStart, overlapEnd).seconds

                                    if (overlapSec >= (workoutDurationSec * 0.70).toLong()) {
                                        if (record.energy.inKilocalories > sessionWideActiveCal) {
                                            sessionWideActiveCal = record.energy.inKilocalories
                                        }
                                    } else {
                                        rawActiveCalSum += record.energy.inKilocalories * (overlapSec.toDouble() / recordSec)
                                    }
                                }
                            }

                            // Await Speed and generate Pace Samples
                            val speedRes = speedTask.await()
                            val paceSamplesList = speedRes.records.flatMap { record ->
                                record.samples.mapNotNull { sample ->
                                    val speedMps = sample.speed.inMetersPerSecond
                                    if (speedMps > 0.1) {
                                        val paceMinPerKm = (1000.0 / (speedMps * 60.0)).toFloat().coerceIn(1.5f, 30.0f)
                                        PaceSample(sample.time.toEpochMilli(), paceMinPerKm)
                                    } else null
                                }
                            }

                            // Await HRV
                            val hrvRes = hrvTask.await()
                            val avgHrv = hrvRes.records.map { it.heartRateVariabilityMillis }.average().takeIf { !it.isNaN() }?.toFloat()
                            val hrvObservationTime = hrvRes.records.map { it.time.toEpochMilli() }.takeIf { it.isNotEmpty() }?.average()?.toLong()
                            val hrvObservations = hrvRes.records.map {
                                HrvObservation(it.time.toEpochMilli(), it.heartRateVariabilityMillis.toFloat(), it.metadata.id)
                            }

                            // Await Sleep
                            val sleepRes = sleepTask.await()
                            val primarySleep = sleepRes.records.maxByOrNull { Duration.between(it.startTime, it.endTime).toMinutes() }
                            val totalSleepMin = Duration.between(primarySleep?.startTime ?: Instant.EPOCH, primarySleep?.endTime ?: Instant.EPOCH).toMinutes().coerceAtLeast(0)
                            val sleepHrs = (totalSleepMin / 60f).takeIf { it > 0f }

                            val deepSleepPct = if (primarySleep != null && totalSleepMin > 0) {
                                val deepSleepMin = primarySleep.stages
                                    .filter { it.stage == SleepSessionRecord.STAGE_TYPE_DEEP }
                                    .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                                (deepSleepMin.toFloat() / totalSleepMin).coerceIn(0f, 1f)
                            } else null

                            val remSleepPct = if (primarySleep != null && totalSleepMin > 0) {
                                val remSleepMin = primarySleep.stages
                                    .filter { it.stage == SleepSessionRecord.STAGE_TYPE_REM }
                                    .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                                (remSleepMin.toFloat() / totalSleepMin).coerceIn(0f, 1f)
                            } else null

                            val aggDist = agg[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0
                            val dist = if (sessionWideDist > 0.0) {
                                sessionWideDist
                            } else if (aggDist > 0.0) {
                                aggDist
                            } else null

                            val totalCalAgg = agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
                            val activeCalAgg = agg[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories

                            val calories = when {
                                sessionWideActiveCal > 0.0 -> sessionWideActiveCal
                                activeCalAgg != null && activeCalAgg > 0.0 -> activeCalAgg
                                totalCalAgg != null && totalCalAgg > 0.0 -> totalCalAgg
                                rawActiveCalSum > 0.0 -> rawActiveCalSum
                                else -> null
                            }

                            val steps = agg[StepsRecord.COUNT_TOTAL]
                            val elevation = agg[ElevationGainedRecord.ELEVATION_GAINED_TOTAL]?.inMeters
                            val avgPower = agg[PowerRecord.POWER_AVG]?.inWatts
                            val coveredHrSec = WorkoutHeartRateProcessor.coveredDurationSeconds(hrSamples)
                            val timeWeightedAvgHr = if (
                                hrSamples.size >= 2 &&
                                (coveredHrSec >= workoutDurationSec * 0.3 || agg[HeartRateRecord.BPM_AVG] == null)
                            ) {
                                WorkoutHeartRateProcessor.calculateTimeWeightedAverageHr(hrSamples)
                            } else null

                            val sessionAvgHr = timeWeightedAvgHr
                                ?: agg[HeartRateRecord.BPM_AVG]?.toDouble()
                                ?: hrSamples.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average()
                            val sessionMaxHr = if (hrSamples.isNotEmpty()) {
                                hrSamples.maxOf { it.bpm }.toDouble()
                            } else {
                                agg[HeartRateRecord.BPM_MAX]?.toDouble()
                            }

                            val durMin = Duration.between(workout.startTime, workout.endTime).toMinutes().toFloat()

                            val dayRhrRecord = allRhrRecords.filter {
                                !it.time.isBefore(workout.startTime.minus(24, ChronoUnit.HOURS)) &&
                                !it.time.isAfter(workout.endTime.plus(12, ChronoUnit.HOURS))
                            }.maxByOrNull { it.time }

                            val workoutRhr = dayRhrRecord?.beatsPerMinute?.toInt()
                            val isRhrEstimated = false

                            WorkoutSessionEntity(
                                id = workout.metadata.id,
                                sourcePackage = workout.metadata.dataOrigin.packageName,
                                startTimeMillis = workout.startTime.toEpochMilli(),
                                endTimeMillis = workout.endTime.toEpochMilli(),
                                durationSeconds = Duration.between(workout.startTime, workout.endTime).seconds,
                                workoutType = mapExerciseType(workout.exerciseType),
                                age = age,
                                weightKg = profileWeight,
                                heightCm = profileHeight,
                                isMale = profileIsMale,
                                restingHeartRate = workoutRhr,
                                estimatedMaxHeartRate = null,
                                averageHeartRate = sessionAvgHr?.toFloat(),
                                peakHeartRate = sessionMaxHr?.toInt(),
                                caloriesKcal = calories?.toFloat(),
                                distanceMeters = dist?.toFloat(),
                                totalSteps = steps?.toInt(),
                                averagePaceMinPerKm = dist?.takeIf { it > 10.0 }?.let { (Duration.between(workout.startTime, workout.endTime).toMinutes().toDouble() / (it / 1000.0)).toFloat() },
                                bestPaceMinPerKm = null,
                                averageCadence = if (durMin > 0 && steps != null) steps.toFloat() / durMin else null,
                                averageStrideLengthMeters = if (steps != null && steps > 0 && dist != null) (dist / steps).toFloat() else null,
                                elevationGainedMeters = elevation?.toFloat(),
                                averagePowerWatts = avgPower?.toFloat(),
                                maxPowerWatts = null,
                                hrvRmssd = avgHrv,
                                hrvObservations = hrvObservations,
                                hrvObservationTimeMillis = hrvObservationTime,
                                sleepHours = sleepHrs,
                                sleepStartTimeMillis = primarySleep?.startTime?.toEpochMilli(),
                                sleepEndTimeMillis = primarySleep?.endTime?.toEpochMilli(),
                                deepSleepPct = deepSleepPct,
                                remSleepPct = remSleepPct,
                                isHrvEstimated = false,
                                isRestingHrEstimated = isRhrEstimated,
                                ambientTempCelsius = null,
                                heatIndex = null,
                                sensorQuality = SensorQuality.UNKNOWN,
                                heartRateSamples = hrSamples,
                                paceSamples = paceSamplesList,
                                stepSamples = stepSamplesList,
                                estimatedVo2Max = null,
                                uthVo2Max = null,
                                cooperVo2Max = null,
                                acsmVo2Max = null,
                                friendVo2Max = null,
                                banisterTrimp = null,
                                edwardsTrimp = null,
                                luciaTrimp = null,
                                trimpScore = null,
                                tsbScore = null,
                                strainScore = null,
                                estimatedRecoveryHours = null,
                                heartRateRecovery = null,
                                readinessScore = null,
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
                                trainingEffectLabel = if (hrSamples.isEmpty()) "Summary" else "Series",
                                hrZoneDistribution = null,
                                paceZoneDistribution = null,
                                confidenceScore = 0.0f,
                                hasMissingHeartRateData = hrSamples.isEmpty(),
                                hasGpsDropouts = false,
                                containsOutlierData = false,
                                notes = "Imported"
                            )
                        } catch (e: Exception) {
                            Log.e("Sync", "Error fetching details for workout ${workout.metadata.id}", e)
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
                entities.addAll(chunkEntities)
            }

            // Sync Rest-Day Sleep & Autonomic Data for local calendar days without recorded workouts
            val exerciseDays = exerciseRecords.map {
                TrainingDataUtils.toLocalEpochDay(it.startTime.toEpochMilli())
            }.toSet()

            val sleepByDay = allSleepRecords.groupBy {
                TrainingDataUtils.toLocalEpochDay(it.endTime.toEpochMilli())
            }
            val todayLocalEpoch = TrainingDataUtils.toLocalEpochDay(System.currentTimeMillis())

            for ((dayEpoch, daySleeps) in sleepByDay) {
                if (dayEpoch !in exerciseDays) {
                    val restId = "REST_$dayEpoch"
                    // Re-sync today and yesterday on every resync so 1-min daily HR and steps
                    // accumulated throughout the rest day update the stored rest-day entry.
                    val shouldRefreshRecentRestDay = dayEpoch >= todayLocalEpoch - 1L
                    if (restId !in entitiesMap.keys || shouldRefreshRecentRestDay || isReprocessNeeded) {
                        val primarySleep = daySleeps.maxByOrNull { Duration.between(it.startTime, it.endTime).toMinutes() }
                        if (primarySleep != null) {
                            val totalSleepMin = Duration.between(primarySleep.startTime, primarySleep.endTime).toMinutes().coerceAtLeast(0)
                            val sleepHrs = (totalSleepMin / 60f).takeIf { it > 0f }

                            val deepSleepPct = if (totalSleepMin > 0) {
                                val deepSleepMin = primarySleep.stages
                                    .filter { it.stage == SleepSessionRecord.STAGE_TYPE_DEEP }
                                    .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                                (deepSleepMin.toFloat() / totalSleepMin).coerceIn(0f, 1f)
                            } else null

                            val remSleepPct = if (totalSleepMin > 0) {
                                val remSleepMin = primarySleep.stages
                                    .filter { it.stage == SleepSessionRecord.STAGE_TYPE_REM }
                                    .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                                (remSleepMin.toFloat() / totalSleepMin).coerceIn(0f, 1f)
                            } else null

                            // Find HRV recorded within the sleep period
                            val dayHrv = allHrvRecords.filter {
                                !it.time.isBefore(primarySleep.startTime.minus(2, ChronoUnit.HOURS)) &&
                                !it.time.isAfter(primarySleep.endTime.plus(2, ChronoUnit.HOURS))
                            }.map { it.heartRateVariabilityMillis }.average().takeIf { !it.isNaN() }?.toFloat()

                            val dayRhrRecord = allRhrRecords.filter {
                                !it.time.isBefore(primarySleep.startTime.minus(12, ChronoUnit.HOURS)) &&
                                !it.time.isAfter(primarySleep.endTime.plus(12, ChronoUnit.HOURS))
                            }.maxByOrNull { it.time }

                            val restRhr = dayRhrRecord?.beatsPerMinute?.toInt()
                            val isRhrEstimated = false

                            // Anchor rest-day window to the local calendar day of dayEpoch
                            val restDayStartMs = TrainingDataUtils.localDayStartMillis(dayEpoch)
                            val restDayEndMs = TrainingDataUtils.localDayStartMillis(dayEpoch + 1L)
                            val restDayStart = Instant.ofEpochMilli(restDayStartMs)
                            val restDayEnd = Instant.ofEpochMilli(restDayEndMs)
                            val workoutWindows = exerciseRecords.map { Pair(it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }
                            val isDuringWorkout = { ts: Long -> workoutWindows.any { (wStart, wEnd) -> ts in wStart..wEnd } }

                            val bgStepRecords = allStepsRecords.filter {
                                !it.startTime.isBefore(restDayStart) && it.endTime.isBefore(restDayEnd) && !isDuringWorkout(it.startTime.toEpochMilli())
                            }
                            val bgSteps = bgStepRecords.sumOf { it.count }.toInt().takeIf { it > 0 }
                            val bgStepSamples = bgStepRecords.map { StepSample(it.startTime.toEpochMilli(), it.count.toInt()) }

                            val bgDist: Float? = null

                            // Daily (non-workout) HR stays 1-min sampled without workout filtering or time-weighting
                            val bgHrSamples = allDailyHrRecords.filter {
                                !it.endTime.isBefore(restDayStart) && !it.startTime.isAfter(restDayEnd)
                            }.flatMap { record ->
                                record.samples.filter {
                                    val ts = it.time.toEpochMilli()
                                    ts in restDayStartMs until restDayEndMs && !isDuringWorkout(ts)
                                }.map { HeartRateSample(it.time.toEpochMilli(), it.beatsPerMinute.toInt()) }
                            }

                            val bgAvgHr = bgHrSamples.map { it.bpm }.average().takeIf { !it.isNaN() }?.toFloat()
                            val bgPeakHr = bgHrSamples.maxOfOrNull { it.bpm }

                            entities.add(
                                WorkoutSessionEntity(
                                    id = restId,
                                    sourcePackage = primarySleep.metadata.dataOrigin.packageName,
                                    startTimeMillis = primarySleep.startTime.toEpochMilli(),
                                    endTimeMillis = primarySleep.endTime.toEpochMilli(),
                                    durationSeconds = 0,
                                    workoutType = WorkoutType.OTHER,
                                    age = age,
                                    weightKg = profileWeight,
                                    heightCm = profileHeight,
                                    isMale = profileIsMale,
                                    restingHeartRate = restRhr,
                                    estimatedMaxHeartRate = null,
                                    averageHeartRate = bgAvgHr,
                                    peakHeartRate = bgPeakHr,
                                    caloriesKcal = null,
                                    distanceMeters = bgDist,
                                    totalSteps = bgSteps,
                                    averagePaceMinPerKm = null,
                                    bestPaceMinPerKm = null,
                                    averageCadence = null,
                                    averageStrideLengthMeters = null,
                                    elevationGainedMeters = null,
                                    averagePowerWatts = null,
                                    maxPowerWatts = null,
                                    hrvRmssd = dayHrv,
                                    hrvObservations = allHrvRecords.filter {
                                        !it.time.isBefore(primarySleep.startTime.minus(2, ChronoUnit.HOURS)) &&
                                        !it.time.isAfter(primarySleep.endTime.plus(2, ChronoUnit.HOURS))
                                    }.map { HrvObservation(it.time.toEpochMilli(), it.heartRateVariabilityMillis.toFloat(), it.metadata.id) },
                                    hrvObservationTimeMillis = allHrvRecords.filter {
                                        !it.time.isBefore(primarySleep.startTime.minus(2, ChronoUnit.HOURS)) &&
                                        !it.time.isAfter(primarySleep.endTime.plus(2, ChronoUnit.HOURS))
                                    }.map { it.time.toEpochMilli() }.takeIf { it.isNotEmpty() }?.average()?.toLong(),
                                    sleepHours = sleepHrs,
                                    sleepStartTimeMillis = primarySleep.startTime.toEpochMilli(),
                                    sleepEndTimeMillis = primarySleep.endTime.toEpochMilli(),
                                    deepSleepPct = deepSleepPct,
                                    remSleepPct = remSleepPct,
                                    isHrvEstimated = false,
                                    isRestingHrEstimated = isRhrEstimated,
                                    ambientTempCelsius = null,
                                    heatIndex = null,
                                    sensorQuality = SensorQuality.UNKNOWN,
                                    heartRateSamples = bgHrSamples,
                                    paceSamples = emptyList(),
                                    stepSamples = bgStepSamples,
                                    estimatedVo2Max = null,
                                    cooperVo2Max = null,
                                    uthVo2Max = null,
                                    acsmVo2Max = null,
                                    friendVo2Max = null,
                                    banisterTrimp = null,
                                    edwardsTrimp = null,
                                    luciaTrimp = null,
                                    trimpScore = null,
                                    tsbScore = null,
                                    strainScore = null,
                                    estimatedRecoveryHours = null,
                                    heartRateRecovery = null,
                                    readinessScore = null,
                                    estimatedRpe = null,
                                    aerobicEfficiency = null,
                                    efficiencyFactor = null,
                                    intensityFactor = null,
                                    mechanicalLoad = null,
                                    locomotionStress = null,
                                    mechanicalDensity = null,
                                    heartRateDriftPercent = 0f,
                                    aerobicLoad = 0f,
                                    anaerobicLoad = 0f,
                                    trainingEffectLabel = "Rest Day",
                                    hrZoneDistribution = null,
                                    paceZoneDistribution = null,
                                    confidenceScore = 0.0f,
                                    hasMissingHeartRateData = bgHrSamples.isEmpty(),
                                    hasGpsDropouts = false,
                                    containsOutlierData = false,
                                    notes = "Rest Day (Sleep Synced)"
                                )
                            )
                        }
                    }
                }
            }

            entities.forEach { entitiesMap[it.id] = it }

            val unifiedEntities = entitiesMap.values.sortedBy { it.startTimeMillis }
            val entitiesToProcess = if (isReprocessNeeded) unifiedEntities else entities

            if (entitiesToProcess.isNotEmpty()) {
                val analyzed = calculateUseCase.execute(entitiesToProcess.map { it.toDomain() }).map { it.toEntity() }
                workoutDao.insertWorkouts(analyzed)
                val sourceSessions = workoutDao.getAllWorkouts().map { it.toDomain() }
                val snapshot = analyzeTrainingStateUseCase.analyze(
                    sourceSessions, sourceSessions.maxOfOrNull { it.endTimeMillis } ?: System.currentTimeMillis())
                fitnessAnalysisRepository?.save(snapshot, sourceSessions)
                userPreferences.markReprocessed(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
                fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                    algorithmVersion = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION.toString(),
                    profileFingerprint = profileFingerprint(workoutDao.getAllWorkouts()),
                    featureSchemaVersion = "1", modelRegistryVersion = "none",
                    lastProcessedSourceTimestamp = sourceSessions.maxOfOrNull { it.endTimeMillis },
                    lastSuccessfulProcessingTimestamp = System.currentTimeMillis(), processingStatus = "COMPLETED",
                ))
            }
        } catch (e: Exception) {
            Log.e("Sync", "Sync error", e)
            fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                algorithmVersion = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION.toString(),
                profileFingerprint = "unknown", featureSchemaVersion = "1", modelRegistryVersion = "none",
                lastProcessedSourceTimestamp = null, lastSuccessfulProcessingTimestamp = null,
                processingStatus = "FAILED",
            ))
            if (isReprocessRequired()) {
                reprocessAndSaveAllWorkouts(force = true)
            }
        }
    }

    companion object { const val DEFAULT_HISTORY_DAYS = 90L }

    private fun mapExerciseType(type: Int): WorkoutType {
        return when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> WorkoutType.WALKING
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> WorkoutType.RUNNING
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> WorkoutType.CYCLING
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> WorkoutType.HIIT
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> WorkoutType.STRENGTH
            else -> WorkoutType.OTHER
        }
    }

    private fun safeLogD(tag: String, msg: String) {
        try { Log.d(tag, msg) } catch (_: Throwable) {}
    }

    private fun safeLogE(tag: String, msg: String, tr: Throwable? = null) {
        try { Log.e(tag, msg, tr) } catch (_: Throwable) {}
    }
}
