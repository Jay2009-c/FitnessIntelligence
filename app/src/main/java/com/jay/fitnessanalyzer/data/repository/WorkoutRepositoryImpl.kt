package com.jay.fitnessanalyzer.data.repository

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.local.WorkoutSessionEntity
import com.jay.fitnessanalyzer.data.local.toDomain
import com.jay.fitnessanalyzer.data.local.toEntity
import com.jay.fitnessanalyzer.domain.model.*
import com.jay.fitnessanalyzer.domain.repository.WorkoutRepository
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase
import com.jay.fitnessanalyzer.domain.usecase.TrainingDataUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.supervisorScope
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class WorkoutRepositoryImpl(
    private val context: Context,
    private val workoutDao: WorkoutDao,
    private val userPreferences: UserPreferences,
    private val calculateUseCase: CalculateAdvancedMetricsUseCase
) : WorkoutRepository {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    private val _summaryState = MutableStateFlow<WorkoutSummaryState>(WorkoutSummaryState.Idle)

    private suspend fun getScientificRestingHr(): Double {
        val now = Instant.now()
        val filter = TimeRangeFilter.between(now.minus(30, ChronoUnit.DAYS), now)
        
        return try {
            // 1. Try RestingHeartRateRecord directly (Samsung Health, Mi Fitness, Garmin, Fitbit)
            val rhrRecords = mutableListOf<RestingHeartRateRecord>()
            var pageToken: String? = null
            do {
                val rhrRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = RestingHeartRateRecord::class,
                        timeRangeFilter = filter,
                        pageToken = pageToken
                    )
                )
                rhrRecords.addAll(rhrRes.records)
                pageToken = rhrRes.pageToken
            } while (pageToken != null)

            if (rhrRecords.isNotEmpty()) {
                val directRhr = rhrRecords.map { it.beatsPerMinute.toDouble() }.average()
                if (!directRhr.isNaN() && directRhr > 0) {
                    return directRhr.coerceIn(38.0, 90.0)
                }
            }

            // 2. Fallback to night-time HR samples
            val hrRecords = mutableListOf<HeartRateRecord>()
            pageToken = null
            do {
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = filter,
                        pageToken = pageToken
                    )
                )
                hrRecords.addAll(response.records)
                pageToken = response.pageToken
            } while (pageToken != null)

            val allHrSamples = hrRecords.flatMap { it.samples }.map { it.beatsPerMinute }.sorted()
            val sleepSamples = hrRecords.flatMap { it.samples }
                .filter { 
                    val hour = it.time.atZone(ZoneId.systemDefault()).hour
                    hour in 2..6 
                }
                .map { it.beatsPerMinute }
                .sorted()
            
            if (sleepSamples.isNotEmpty()) {
                val index = (sleepSamples.size * 0.01).toInt()
                sleepSamples[index].toDouble().coerceIn(38.0, 80.0)
            } else if (allHrSamples.isNotEmpty()) {
                val index = (allHrSamples.size * 0.01).toInt()
                allHrSamples[index].toDouble().coerceIn(38.0, 85.0)
            } else 60.0
        } catch (_: Exception) {
            60.0
        }
    }

    override suspend fun reprocessAndSaveAllWorkouts(force: Boolean) {
        val currentVersion = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION
        if (!force && !userPreferences.isReprocessRequired(currentVersion)) {
            return
        }

        try {
            val existingEntities = workoutDao.getAllWorkouts()
            if (existingEntities.isEmpty()) {
                userPreferences.markReprocessed(currentVersion)
                return
            }

            val profile = userPreferences.getUserProfile()
            val updatedEntities = existingEntities.map { entity ->
                val entityAge = profile.age ?: entity.age ?: 30
                val entityMaxHr = (208.0 - (0.7 * entityAge)).toInt()
                entity.copy(
                    age = entityAge,
                    weightKg = profile.weightKg ?: entity.weightKg,
                    heightCm = profile.heightCm ?: entity.heightCm,
                    isMale = profile.isMale ?: entity.isMale,
                    estimatedMaxHeartRate = entityMaxHr
                )
            }.sortedBy { it.startTimeMillis }

            val domainSessions = updatedEntities.map { it.toDomain() }
            val reprocessedDomain = calculateUseCase.execute(domainSessions)
            val reprocessedEntities = reprocessedDomain.map { it.toEntity() }

            workoutDao.insertWorkouts(reprocessedEntities)
            userPreferences.markReprocessed(currentVersion)
            safeLogD("WorkoutRepository", "Successfully reprocessed and saved ${reprocessedEntities.size} workouts with algorithm version $currentVersion")
        } catch (e: Exception) {
            safeLogE("WorkoutRepository", "Failed to reprocess workouts", e)
        }
    }

    override suspend fun runLocalHealthConnectSync() = supervisorScope {
        val isReprocessNeeded = userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
        try {
            val exerciseRecords = mutableListOf<ExerciseSessionRecord>()
            var pageToken: String? = null
            val timeFilter90d = TimeRangeFilter.after(Instant.now().minus(90, ChronoUnit.DAYS))
            do {
                val exerciseRequest = ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = timeFilter90d,
                    pageToken = pageToken
                )
                val exerciseResponse = client.readRecords(exerciseRequest)
                exerciseRecords.addAll(exerciseResponse.records)
                pageToken = exerciseResponse.pageToken
            } while (pageToken != null)

            // Fetch Sleep and HRV Records across the 90-day window to cover rest days
            val allSleepRecords = mutableListOf<SleepSessionRecord>()
            var sleepToken: String? = null
            do {
                val sleepRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = timeFilter90d,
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
                        timeRangeFilter = timeFilter90d,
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
                        timeRangeFilter = timeFilter90d,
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
                        timeRangeFilter = timeFilter90d,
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
                        timeRangeFilter = timeFilter90d,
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

            val restHr = getScientificRestingHr()
            val profile = userPreferences.getUserProfile()
            val age = profile.age ?: 30
            val maxHr = (208.0 - (0.7 * age)).toInt()
            val profileWeight = profile.weightKg
            val profileHeight = profile.heightCm
            val profileIsMale = profile.isMale ?: true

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

                            // Await Steps and calculate interval overlap proportional sum
                            val stepsRes = stepsTask.await()
                            var calculatedStepsSum = 0.0
                            val stepSamplesList = mutableListOf<StepSample>()

                            for (record in stepsRes.records) {
                                val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime

                                if (overlapEnd.isAfter(overlapStart)) {
                                    val recordSec = Duration.between(record.startTime, record.endTime).seconds.coerceAtLeast(1)
                                    val overlapSec = Duration.between(overlapStart, overlapEnd).seconds
                                    val propSteps = record.count * (overlapSec.toDouble() / recordSec)

                                    calculatedStepsSum += propSteps
                                    stepSamplesList.add(StepSample(overlapStart.toEpochMilli(), propSteps.toInt()))
                                }
                            }

                            // Await Distance and calculate interval overlap proportional sum fallback
                            // (workoutDurationSec reused across HR, Distance, and Active Calories)

                            // Await Distance and evaluate both interval overlap sum and session-wide records
                            val distRes = distTask.await()
                            var calculatedDistSum = 0.0
                            var sessionWideDist = 0.0
                            for (record in distRes.records) {
                                val overlapStart = if (record.startTime.isAfter(workout.startTime)) record.startTime else workout.startTime
                                val overlapEnd = if (record.endTime.isBefore(workout.endTime)) record.endTime else workout.endTime

                                if (overlapEnd.isAfter(overlapStart)) {
                                    val recordSec = Duration.between(record.startTime, record.endTime).seconds.coerceAtLeast(1)
                                    val overlapSec = Duration.between(overlapStart, overlapEnd).seconds

                                    if (overlapSec >= (workoutDurationSec * 0.70).toLong()) {
                                        if (record.distance.inMeters > sessionWideDist) {
                                            sessionWideDist = record.distance.inMeters
                                        }
                                    } else {
                                        calculatedDistSum += record.distance.inMeters * (overlapSec.toDouble() / recordSec)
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
                            } else {
                                calculatedDistSum
                            }

                            val totalCalAgg = agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
                            val activeCalAgg = agg[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories

                            val calories = if (sessionWideActiveCal > 0.0) {
                                val bmr24h = (10.0 * (profileWeight ?: 70f)) + (6.25 * (profileHeight ?: 175f)) - (5.0 * age) + (if (profileIsMale) 5.0 else -161.0)
                                val proRatedBmr = bmr24h * (workoutDurationSec.toDouble() / 86400.0)
                                sessionWideActiveCal + proRatedBmr
                            } else if (activeCalAgg != null && activeCalAgg > 0) {
                                val bmr24h = (10.0 * (profileWeight ?: 70f)) + (6.25 * (profileHeight ?: 175f)) - (5.0 * age) + (if (profileIsMale) 5.0 else -161.0)
                                val proRatedBmr = bmr24h * (workoutDurationSec.toDouble() / 86400.0)
                                activeCalAgg + proRatedBmr
                            } else if (totalCalAgg != null && totalCalAgg > 0) {
                                totalCalAgg
                            } else if (rawActiveCalSum > 0.0) {
                                val bmr24h = (10.0 * (profileWeight ?: 70f)) + (6.25 * (profileHeight ?: 175f)) - (5.0 * age) + (if (profileIsMale) 5.0 else -161.0)
                                val proRatedBmr = bmr24h * (workoutDurationSec.toDouble() / 86400.0)
                                rawActiveCalSum + proRatedBmr
                            } else {
                                null
                            }

                            val steps = if (calculatedStepsSum > 0.0) calculatedStepsSum.toInt().toLong() else agg[StepsRecord.COUNT_TOTAL]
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
                                ?: (if (hrSamples.isNotEmpty()) hrSamples.map { it.bpm }.average() else 120.0)
                            val sessionMaxHr = if (hrSamples.isNotEmpty()) {
                                hrSamples.maxOf { it.bpm }.toDouble()
                            } else {
                                agg[HeartRateRecord.BPM_MAX]?.toDouble() ?: 170.0
                            }

                            val durMin = Duration.between(workout.startTime, workout.endTime).toMinutes().toFloat()

                            val dayRhrRecord = allRhrRecords.filter {
                                !it.time.isBefore(workout.startTime.minus(24, ChronoUnit.HOURS)) &&
                                !it.time.isAfter(workout.endTime.plus(12, ChronoUnit.HOURS))
                            }.maxByOrNull { it.time }

                            val workoutRhr = dayRhrRecord?.beatsPerMinute?.toInt() ?: restHr.toInt()
                            val isRhrEstimated = dayRhrRecord == null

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
                                estimatedMaxHeartRate = maxHr,
                                averageHeartRate = sessionAvgHr.toFloat(),
                                peakHeartRate = sessionMaxHr.toInt(),
                                caloriesKcal = calories?.toFloat(),
                                distanceMeters = dist.toFloat(),
                                totalSteps = steps?.toInt(),
                                averagePaceMinPerKm = if (dist > 10.0) (Duration.between(workout.startTime, workout.endTime).toMinutes().toDouble() / (dist / 1000.0)).toFloat() else null,
                                bestPaceMinPerKm = null,
                                averageCadence = if (durMin > 0 && steps != null) steps.toFloat() / durMin else null,
                                averageStrideLengthMeters = if (steps != null && steps > 0) (dist / steps).toFloat() else null,
                                elevationGainedMeters = elevation?.toFloat(),
                                averagePowerWatts = avgPower?.toFloat(),
                                maxPowerWatts = null,
                                hrvRmssd = avgHrv,
                                sleepHours = sleepHrs,
                                deepSleepPct = deepSleepPct,
                                remSleepPct = remSleepPct,
                                isHrvEstimated = false,
                                isRestingHrEstimated = isRhrEstimated,
                                ambientTempCelsius = null,
                                heatIndex = null,
                                sensorQuality = if (hrSamples.isEmpty()) SensorQuality.POOR else SensorQuality.EXCELLENT,
                                heartRateSamples = hrSamples,
                                paceSamples = paceSamplesList,
                                stepSamples = stepSamplesList,
                                estimatedVo2Max = 0f,
                                uthVo2Max = null,
                                cooperVo2Max = null,
                                acsmVo2Max = null,
                                friendVo2Max = null,
                                banisterTrimp = null,
                                edwardsTrimp = null,
                                luciaTrimp = null,
                                trimpScore = 0f,
                                tsbScore = 0f,
                                strainScore = 0f,
                                estimatedRecoveryHours = 0,
                                heartRateRecovery = null,
                                readinessScore = 100f,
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
                                confidenceScore = 1.0f,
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

                            val restRhr = dayRhrRecord?.beatsPerMinute?.toInt() ?: restHr.toInt()
                            val isRhrEstimated = dayRhrRecord == null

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

                            val bgDist = if (bgSteps != null && bgSteps > 0) {
                                val hM = (profileHeight ?: 175f) / 100f
                                (bgSteps * hM * 0.415f).coerceAtLeast(0f)
                            } else 0f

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
                                    estimatedMaxHeartRate = maxHr,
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
                                    sleepHours = sleepHrs,
                                    deepSleepPct = deepSleepPct,
                                    remSleepPct = remSleepPct,
                                    isHrvEstimated = dayHrv == null,
                                    isRestingHrEstimated = isRhrEstimated,
                                    ambientTempCelsius = null,
                                    heatIndex = null,
                                    sensorQuality = SensorQuality.GOOD,
                                    heartRateSamples = bgHrSamples,
                                    paceSamples = emptyList(),
                                    stepSamples = bgStepSamples,
                                    estimatedVo2Max = null,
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
                                    readinessScore = 100f,
                                    estimatedRpe = null,
                                    aerobicEfficiency = null,
                                    efficiencyFactor = null,
                                    intensityFactor = null,
                                    mechanicalLoad = 0f,
                                    locomotionStress = 0f,
                                    mechanicalDensity = 0f,
                                    heartRateDriftPercent = 0f,
                                    aerobicLoad = 0f,
                                    anaerobicLoad = 0f,
                                    trainingEffectLabel = "Rest Day",
                                    hrZoneDistribution = null,
                                    paceZoneDistribution = null,
                                    confidenceScore = 1.0f,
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

            val unifiedEntities = entitiesMap.values.map { entity ->
                val entityAge = profile.age ?: entity.age ?: 30
                val entityMaxHr = (208.0 - (0.7 * entityAge)).toInt()
                entity.copy(
                    age = entityAge,
                    weightKg = profile.weightKg ?: entity.weightKg,
                    heightCm = profile.heightCm ?: entity.heightCm,
                    isMale = profile.isMale ?: entity.isMale,
                    estimatedMaxHeartRate = entityMaxHr
                )
            }.sortedBy { it.startTimeMillis }

            if (unifiedEntities.isNotEmpty()) {
                val analyzed = calculateUseCase.execute(unifiedEntities.map { it.toDomain() }).map { it.toEntity() }
                workoutDao.insertWorkouts(analyzed)
                userPreferences.markReprocessed(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
            }
        } catch (e: Exception) {
            Log.e("Sync", "Sync error", e)
            if (userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)) {
                reprocessAndSaveAllWorkouts(force = true)
            }
        }
    }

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
