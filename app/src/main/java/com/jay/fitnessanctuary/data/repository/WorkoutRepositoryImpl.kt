package com.jay.fitnessanctuary.data.repository

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.jay.fitnessanctuary.data.local.UserPreferences
import com.jay.fitnessanctuary.data.local.FitnessAnalysisDao
import com.jay.fitnessanctuary.data.local.ProcessingStateEntity
import com.jay.fitnessanctuary.data.local.WorkoutDao
import com.jay.fitnessanctuary.data.local.WorkoutSessionEntity
import com.jay.fitnessanctuary.data.local.SyncCoverageEntity
import com.jay.fitnessanctuary.data.local.toDomain
import com.jay.fitnessanctuary.data.local.toEntity
import com.jay.fitnessanctuary.domain.model.*
import com.jay.fitnessanctuary.domain.model.observation.*
import com.jay.fitnessanctuary.domain.repository.WorkoutRepository
import com.jay.fitnessanctuary.domain.usecase.CalculateAdvancedMetricsUseCase
import com.jay.fitnessanctuary.domain.usecase.AnalyzeTrainingStateUseCase
import com.jay.fitnessanctuary.domain.quality.SyncPermissionPolicy
import com.jay.fitnessanctuary.domain.usecase.TrainingDataUtils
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

    data class AvailableHistory(val requestedDays: Long, val earliestReturnedMillis: Long?, val recordCount: Int,
        val requestedStartMillis: Long, val requestedEndMillis: Long, val latestReturnedMillis: Long?,
        val sourcesCovered: Set<String>, val complete: Boolean)

    suspend fun availableHistory(): AvailableHistory {
        val rows = workoutDao.getAllWorkouts()
        val timePolicy = userPreferences.getAnalysisTimePolicy()
        val now = System.currentTimeMillis()
        val requestedStart = now - requestedHistoryDays * 86_400_000L
        val observations = fitnessAnalysisDao?.rawObservationsFor("local-profile", now).orEmpty()
        val earliest = listOfNotNull(rows.minOfOrNull { it.startTimeMillis }, observations.minOfOrNull { it.startTimeMillis }).minOrNull()
        val latest = listOfNotNull(rows.maxOfOrNull { it.endTimeMillis }, observations.maxOfOrNull { it.endTimeMillis ?: it.startTimeMillis }).maxOrNull()
        val sourceKeys = observations.mapNotNull { it.metricKey }.toSet() + if (rows.isNotEmpty()) setOf("workout") else emptySet()
        val zone = ZoneId.of(timePolicy.zoneId)
        val coverage = fitnessAnalysisDao?.syncCoverage("local-profile", zone.id).orEmpty()
        val requiredCoverageSources = setOf("exercise", "exercise_details", "sleep", "hrv", "resting_hr", "steps", "heart_rate", "distance", "calories", "active_calories", "elevation", "power", "speed")
        val completeCoverageDays = coverage.filter { it.status == "COMPLETE" &&
            it.requestedStartMillis <= requestedStart + 86_400_000L && it.requestedEndMillis >= now - 86_400_000L && it.sourceKey in requiredCoverageSources }
            .groupBy { it.dayKey }
        val expectedDays = java.time.LocalDate.ofInstant(Instant.ofEpochMilli(requestedStart), zone)
            .datesUntil(java.time.LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).plusDays(1)).count().toInt()
        val historyComplete = completeCoverageDays.size >= expectedDays && completeCoverageDays.values.all { dayRows ->
            dayRows.map { it.sourceKey }.toSet().containsAll(requiredCoverageSources)
        }
        return AvailableHistory(requestedHistoryDays, earliest, rows.size + observations.size, requestedStart, now, latest,
            sourceKeys, historyComplete && earliest != null && earliest <= requestedStart && latest != null && latest >= now - 86_400_000L)
    }

    suspend fun isReprocessRequired(): Boolean {
        val version = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION.toString()
        val persisted = fitnessAnalysisDao?.processingState()
        return if (persisted != null) {
            persisted.algorithmVersion != version || persisted.processingStatus !in setOf("COMPLETED", "COMPLETED_EMPTY")
        } else userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
    }

    suspend fun recordSessionRpe(sessionId: String, rpeCr10: Float) {
        require(rpeCr10.isFinite() && rpeCr10 in 0f..10f)
        workoutDao.updateSessionRpe(sessionId, rpeCr10, System.currentTimeMillis())
        reprocessAndSaveAllWorkouts(force = true)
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
            val analysisAsOf = System.currentTimeMillis()
            val timePolicy = userPreferences.getAnalysisTimePolicy()
            val priorBaselines = fitnessAnalysisRepository?.loadBaselineSnapshots("local-profile", "HRV_RMSSD", "DAILY_AUTONOMIC", analysisAsOf).orEmpty()
            val snapshot = analyzeTrainingStateUseCase.analyze(
                reprocessedDomain, analysisAsOf, heartRateReference = fitnessAnalysisRepository?.latestEligible("local-profile", analysisAsOf),
                completeDays = completeSyncDays(), availableBaselines = priorBaselines, timePolicy = timePolicy)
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

    override suspend fun runLocalHealthConnectSync() = supervisorScope<Unit> {
        val isReprocessNeeded = isReprocessRequired()
        val timePolicy = userPreferences.getAnalysisTimePolicy()
        try {
            val permissionSources = mapOf(
                "exercise" to HealthPermission.getReadPermission(ExerciseSessionRecord::class),
                "sleep" to HealthPermission.getReadPermission(SleepSessionRecord::class),
                "hrv" to HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
                "resting_hr" to HealthPermission.getReadPermission(RestingHeartRateRecord::class),
                "steps" to HealthPermission.getReadPermission(StepsRecord::class),
                "heart_rate" to HealthPermission.getReadPermission(HeartRateRecord::class),
                "distance" to HealthPermission.getReadPermission(DistanceRecord::class),
                "calories" to HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
                "active_calories" to HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
                "elevation" to HealthPermission.getReadPermission(ElevationGainedRecord::class),
                "power" to HealthPermission.getReadPermission(PowerRecord::class),
                "speed" to HealthPermission.getReadPermission(SpeedRecord::class),
            )
            val missingPermissions = permissionSources.filterValues { it !in client.permissionController.getGrantedPermissions() }.keys
            val detailPermissionKeys = setOf("distance", "calories", "active_calories", "elevation", "power", "speed", "steps", "hrv", "sleep", "heart_rate")
            val coverageMissingPermissions = missingPermissions + if (missingPermissions.any { it in detailPermissionKeys }) setOf("exercise_details") else emptySet()
            val exerciseRecords = mutableListOf<ExerciseSessionRecord>()
            var pageToken: String? = null
            val timeFilter = TimeRangeFilter.after(Instant.now().minus(requestedHistoryDays, ChronoUnit.DAYS))
            if ("exercise" !in missingPermissions) do {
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
            if ("sleep" !in missingPermissions) do {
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
            if ("hrv" !in missingPermissions) do {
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
            if ("resting_hr" !in missingPermissions) do {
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
            if ("steps" !in missingPermissions) do {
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
            if ("heart_rate" !in missingPermissions) do {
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

            val canonical = buildList<PhysiologicalObservation<Double>> {
                allHrvRecords.forEach { r -> add(CanonicalObservationMapper.map(ObservationMetric.HRV_RMSSD, r.heartRateVariabilityMillis.toDouble(), "ms", r.time.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName, r.metadata.id, "DAILY_AUTONOMIC", MeasurementProvenance.DIRECT_HEALTH_CONNECT)) }
                allRhrRecords.forEach { r -> add(CanonicalObservationMapper.map(ObservationMetric.RESTING_HEART_RATE, r.beatsPerMinute.toDouble(), "bpm", r.time.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName, r.metadata.id, "DAILY_RESTING", MeasurementProvenance.DIRECT_HEALTH_CONNECT)) }
                allSleepRecords.forEach { r ->
                    val asleepIntervals = r.stages.filter { it.stage != SleepSessionRecord.STAGE_TYPE_AWAKE && it.stage != SleepSessionRecord.STAGE_TYPE_UNKNOWN }
                        .map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }.sortedBy { it.first }
                    var asleepMillis = 0L
                    var intervalStart: Long? = null; var intervalEnd: Long? = null
                    asleepIntervals.forEach { (start, end) ->
                        if (intervalStart == null) { intervalStart = start; intervalEnd = end }
                        else if (start <= intervalEnd!!) intervalEnd = maxOf(intervalEnd!!, end)
                        else { asleepMillis += intervalEnd!! - intervalStart!!; intervalStart = start; intervalEnd = end }
                    }
                    if (intervalStart != null) asleepMillis += intervalEnd!! - intervalStart!!
                    add(CanonicalObservationMapper.map(ObservationMetric.SLEEP_DURATION, asleepMillis / 3_600_000.0, "h", r.startTime.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName, r.metadata.id, "NIGHTLY_SLEEP", MeasurementProvenance.DIRECT_HEALTH_CONNECT, endTimeMillis = r.endTime.toEpochMilli()))
                    add(CanonicalObservationMapper.map(ObservationMetric.TIME_IN_BED, java.time.Duration.between(r.startTime, r.endTime).toMillis() / 3_600_000.0, "h", r.startTime.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName, "${r.metadata.id}:interval", "NIGHTLY_SLEEP", MeasurementProvenance.DIRECT_HEALTH_CONNECT, endTimeMillis = r.endTime.toEpochMilli()))
                }
                allStepsRecords.forEach { r -> add(CanonicalObservationMapper.map(ObservationMetric.STEPS, r.count.toDouble(), "count", r.startTime.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName, r.metadata.id, "DAILY_ACTIVITY", MeasurementProvenance.DIRECT_HEALTH_CONNECT, endTimeMillis = r.endTime.toEpochMilli())) }
                allDailyHrRecords.forEach { r -> r.samples.forEach { sample ->
                    add(CanonicalObservationMapper.map(ObservationMetric.HEART_RATE, sample.beatsPerMinute.toDouble(), "bpm",
                        sample.time.toEpochMilli(), "local-profile", r.metadata.dataOrigin.packageName,
                        "${r.metadata.id}:${sample.time.toEpochMilli()}", "DAILY_ACTIVITY", MeasurementProvenance.DIRECT_HEALTH_CONNECT))
                } }
            }.let(CanonicalObservationMapper::deduplicateObservations)
            fitnessAnalysisRepository?.saveCanonicalObservations(canonical)
            val zone = ZoneId.of(timePolicy.zoneId)
            val syncEnd = Instant.now()
            val syncStart = syncEnd.minus(requestedHistoryDays, ChronoUnit.DAYS)
            val sourceRecords: Map<String, List<Pair<Long, Long>>> = mapOf(
                "exercise" to exerciseRecords.map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() },
                "sleep" to allSleepRecords.map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() },
                "hrv" to allHrvRecords.map { it.time.toEpochMilli() to it.time.toEpochMilli() },
                "resting_hr" to allRhrRecords.map { it.time.toEpochMilli() to it.time.toEpochMilli() },
                "steps" to allStepsRecords.map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() },
                "heart_rate" to allDailyHrRecords.flatMap { r -> r.samples.map { it.time.toEpochMilli() to it.time.toEpochMilli() } },
                "distance" to emptyList(), "calories" to emptyList(), "active_calories" to emptyList(),
                "elevation" to emptyList(), "power" to emptyList(),
                "speed" to emptyList(),
                "exercise_details" to exerciseRecords.map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() },
            )
            val coverageRows = buildList {
                val first = syncStart.atZone(zone).toLocalDate()
                val last = syncEnd.atZone(zone).toLocalDate()
                var date = first
                while (!date.isAfter(last)) {
                    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
                    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    sourceRecords.forEach { (source, intervals) ->
                        val inDay = intervals.filter { it.first < end && it.second >= start }
                        add(SyncCoverageEntity("local-profile", date.toString(), zone.id, source,
                            SyncPermissionPolicy.statusFor(source, coverageMissingPermissions),
                            syncStart.toEpochMilli(), syncEnd.toEpochMilli(), inDay.minOfOrNull { it.first },
                            inDay.maxOfOrNull { it.second }, inDay.size, syncEnd.toEpochMilli()))
                    }
                    date = date.plusDays(1)
                }
            }
            fitnessAnalysisDao?.saveSyncCoverage(coverageRows)

            val targetExerciseRecords = if (isReprocessNeeded) {
                exerciseRecords
            } else {
                exerciseRecords.filter { it.metadata.id !in entitiesMap.keys }
            }
            val safeExerciseRecords = if (missingPermissions.any { it in detailPermissionKeys }) emptyList() else targetExerciseRecords

            val profile = userPreferences.getUserProfile()
            val age = profile.age
            val profileWeight = profile.weightKg
            val profileHeight = profile.heightCm
            val profileIsMale = profile.isMale

            val entities = mutableListOf<WorkoutSessionEntity>()
            val workoutCanonical = java.util.concurrent.ConcurrentLinkedQueue<PhysiologicalObservation<Double>>()

            // Process workout records
            for (chunk in safeExerciseRecords.chunked(4)) {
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

                            val powerTask = async {
                                client.readRecords(
                                    ReadRecordsRequest(
                                        PowerRecord::class,
                                        TimeRangeFilter.between(workout.startTime, workout.endTime)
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

                            // 6. Health Connect Aggregate Request
                            val aggregatePermissionsPresent = setOf("distance", "calories", "active_calories", "elevation", "power", "steps", "heart_rate").none { it in missingPermissions }
                            val agg = if (aggregatePermissionsPresent) runCatching { client.aggregate(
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
                            ) }.getOrNull() else null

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
                                    workoutCanonical.add(CanonicalObservationMapper.map(ObservationMetric.DISTANCE,
                                        record.distance.inMeters, "m", record.startTime.toEpochMilli(), "local-profile",
                                        record.metadata.dataOrigin.packageName, record.metadata.id, mapExerciseType(workout.exerciseType).name,
                                        MeasurementProvenance.DIRECT_HEALTH_CONNECT, endTimeMillis = record.endTime.toEpochMilli()))
                                    val overlapSec = Duration.between(overlapStart, overlapEnd).seconds

                                    if (overlapSec >= (workoutDurationSec * 0.70).toLong()) {
                                        if (record.distance.inMeters > sessionWideDist) {
                                            sessionWideDist = record.distance.inMeters
                                        }
                                    }
                                }
                            }

                            val powerRes = powerTask.await()
                            powerRes.records.forEach { record ->
                                record.samples.forEach { sample ->
                                    workoutCanonical.add(CanonicalObservationMapper.map(ObservationMetric.POWER,
                                        sample.power.inWatts, "W", sample.time.toEpochMilli(), "local-profile",
                                        record.metadata.dataOrigin.packageName,
                                        "${record.metadata.id}:${sample.time.toEpochMilli()}", mapExerciseType(workout.exerciseType).name,
                                        MeasurementProvenance.DIRECT_HEALTH_CONNECT))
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
                            val associatedHrvRecords = allHrvRecords.filter {
                                !it.time.isBefore(workout.startTime.minus(24, ChronoUnit.HOURS)) && !it.time.isAfter(workout.endTime)
                            }
                            val avgHrv = associatedHrvRecords.map { it.heartRateVariabilityMillis }.average().takeIf { !it.isNaN() }?.toFloat()
                            val hrvObservationTime = associatedHrvRecords.map { it.time.toEpochMilli() }.takeIf { it.isNotEmpty() }?.average()?.toLong()
                            val hrvObservations = associatedHrvRecords.map {
                                HrvObservation(it.time.toEpochMilli(), it.heartRateVariabilityMillis.toFloat(), it.metadata.id)
                            }

                            val associatedSleepRecords = allSleepRecords.filter {
                                it.startTime <= workout.endTime && it.endTime >= workout.startTime.minus(24, ChronoUnit.HOURS)
                            }
                            val primarySleep = associatedSleepRecords.maxByOrNull { Duration.between(it.startTime, it.endTime).toMinutes() }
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

                            val aggDist = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inMeters ?: 0.0
                            val dist = if (sessionWideDist > 0.0) {
                                sessionWideDist
                            } else if (aggDist > 0.0) {
                                aggDist
                            } else null

                            val totalCalAgg = agg?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories
                            val activeCalAgg = agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories

                            val calories = when {
                                sessionWideActiveCal > 0.0 -> sessionWideActiveCal
                                activeCalAgg != null && activeCalAgg > 0.0 -> activeCalAgg
                                totalCalAgg != null && totalCalAgg > 0.0 -> totalCalAgg
                                rawActiveCalSum > 0.0 -> rawActiveCalSum
                                else -> null
                            }

                            val steps = agg?.get(StepsRecord.COUNT_TOTAL)
                            val elevation = agg?.get(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)?.inMeters
                            val avgPower = agg?.get(PowerRecord.POWER_AVG)?.inWatts
                            val coveredHrSec = WorkoutHeartRateProcessor.coveredDurationSeconds(hrSamples)
                            val timeWeightedAvgHr = if (
                                hrSamples.size >= 2 &&
                                (coveredHrSec >= workoutDurationSec * 0.3 || agg?.get(HeartRateRecord.BPM_AVG) == null)
                            ) {
                                WorkoutHeartRateProcessor.calculateTimeWeightedAverageHr(hrSamples)
                            } else null

                            val sessionAvgHr = timeWeightedAvgHr
                                ?: agg?.get(HeartRateRecord.BPM_AVG)?.toDouble()
                                ?: hrSamples.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average()
                            val sessionMaxHr = if (hrSamples.isNotEmpty()) {
                                hrSamples.maxOf { it.bpm }.toDouble()
                            } else {
                                agg?.get(HeartRateRecord.BPM_MAX)?.toDouble()
                            }

                            val durMin = Duration.between(workout.startTime, workout.endTime).toMinutes().toFloat()

                            val dayRhrRecord = allRhrRecords.filter {
                                !it.time.isBefore(workout.startTime.minus(24, ChronoUnit.HOURS)) &&
                                !it.time.isAfter(workout.startTime)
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
                                restingHeartRateObservationTimeMillis = dayRhrRecord?.time?.toEpochMilli(),
                                restingHeartRateSourceRecordId = dayRhrRecord?.metadata?.id,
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

            // Daily observations are persisted independently; no synthetic rest-day workouts are created.

            entities.forEach { entitiesMap[it.id] = it }

            val unifiedEntities = entitiesMap.values.sortedBy { it.startTimeMillis }
            val entitiesToProcess = if (isReprocessNeeded) unifiedEntities else entities

            if (entitiesToProcess.isNotEmpty()) {
                val analyzed = calculateUseCase.execute(entitiesToProcess.map { it.toDomain() }).map { it.toEntity() }
                workoutDao.insertWorkouts(analyzed)
                userPreferences.markReprocessed(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)
            }
            fitnessAnalysisRepository?.saveCanonicalObservations(CanonicalObservationMapper.deduplicateObservations(workoutCanonical.toList()))
            val sourceSessions = workoutDao.getAllWorkouts().map { it.toDomain() }
            val analysisAsOf = System.currentTimeMillis()
            val priorBaselines = fitnessAnalysisRepository?.loadBaselineSnapshots("local-profile", "HRV_RMSSD", "DAILY_AUTONOMIC", analysisAsOf).orEmpty()
            val timePolicy = userPreferences.getAnalysisTimePolicy()
            val snapshot = analyzeTrainingStateUseCase.analyze(sourceSessions, analysisAsOf,
                heartRateReference = fitnessAnalysisRepository?.latestEligible("local-profile", analysisAsOf),
                completeDays = completeSyncDays(), availableBaselines = priorBaselines, timePolicy = timePolicy)
            fitnessAnalysisRepository?.save(snapshot, sourceSessions)
            fitnessAnalysisDao?.saveProcessingState(ProcessingStateEntity(
                algorithmVersion = CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION.toString(),
                profileFingerprint = profileFingerprint(workoutDao.getAllWorkouts()), featureSchemaVersion = "1", modelRegistryVersion = "none",
                lastProcessedSourceTimestamp = sourceSessions.maxOfOrNull { it.endTimeMillis },
                lastSuccessfulProcessingTimestamp = if (missingPermissions.isEmpty()) analysisAsOf else null,
                processingStatus = SyncPermissionPolicy.processingStatus(missingPermissions, entitiesToProcess.isNotEmpty())))
        } catch (e: Exception) {
            Log.e("Sync", "Sync error", e)
            val failedAt = System.currentTimeMillis()
            val zone = ZoneId.of(timePolicy.zoneId)
            val start = Instant.ofEpochMilli(failedAt).minus(requestedHistoryDays, ChronoUnit.DAYS)
            val failedRows = buildList {
                val first = start.atZone(zone).toLocalDate(); val last = Instant.ofEpochMilli(failedAt).atZone(zone).toLocalDate()
                var day = first
                while (!day.isAfter(last)) {
                    listOf("exercise", "sleep", "hrv", "resting_hr", "steps", "heart_rate").forEach { source ->
                        add(SyncCoverageEntity("local-profile", day.toString(), zone.id, source, "SYNC_FAILED",
                            start.toEpochMilli(), failedAt, null, null, 0, failedAt))
                    }
                    day = day.plusDays(1)
                }
            }
            runCatching { fitnessAnalysisDao?.saveSyncCoverage(failedRows) }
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

    companion object { const val DEFAULT_HISTORY_DAYS = 365L }

    private suspend fun completeSyncDays(): Set<Long> {
        val zone = ZoneId.of(userPreferences.getAnalysisTimePolicy().zoneId)
        val rows = fitnessAnalysisDao?.syncCoverage("local-profile", zone.id).orEmpty()
        return rows.filter { it.status == "COMPLETE" }.groupBy { it.dayKey }
            .filterValues { dayRows -> dayRows.any { it.sourceKey == "exercise" } && dayRows.any { it.sourceKey == "exercise_details" } }
            .keys.mapNotNull { runCatching { java.time.LocalDate.parse(it).toEpochDay() }.getOrNull() }.toSet()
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
