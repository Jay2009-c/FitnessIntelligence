package com.jay.fitnessanctuary.data.repository

import com.google.gson.Gson
import com.jay.fitnessanctuary.data.local.DailyStateEntity
import com.jay.fitnessanctuary.data.local.FitnessAnalysisDao
import com.jay.fitnessanctuary.data.local.MetricEstimateEntity
import com.jay.fitnessanctuary.data.local.PersonalBaselineEntity
import com.jay.fitnessanctuary.data.local.RawObservationEntity
import com.jay.fitnessanctuary.data.local.SessionAnalysisEntity
import com.jay.fitnessanctuary.domain.model.state.AnalysisSnapshot
import com.jay.fitnessanctuary.domain.model.state.PersistedDailyLoadState
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.domain.model.HeartRateReference
import com.jay.fitnessanctuary.domain.model.ProfileSnapshot
import com.jay.fitnessanctuary.data.local.HeartRateReferenceEntity
import com.jay.fitnessanctuary.data.local.ProfileSnapshotEntity
import com.jay.fitnessanctuary.domain.repository.HeartRateReferenceRepository
import com.jay.fitnessanctuary.domain.model.observation.ObservationMetric
import com.jay.fitnessanctuary.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanctuary.domain.model.observation.SourceQuality
import com.jay.fitnessanctuary.domain.personalization.BaselineUpdatePolicy
import com.jay.fitnessanctuary.domain.personalization.PersonalBaselineEstimator
import java.time.LocalDate
import java.time.ZoneId
import java.security.MessageDigest
import kotlinx.coroutines.flow.map

/** Persists a versioned deterministic snapshot without promoting legacy cached metrics. */
class FitnessAnalysisRepository(
    private val dao: FitnessAnalysisDao,
    private val gson: Gson = Gson(),
    private val baselineEstimator: PersonalBaselineEstimator = PersonalBaselineEstimator(),
    private val baselinePolicy: BaselineUpdatePolicy = BaselineUpdatePolicy(),
) : HeartRateReferenceRepository {
    override suspend fun save(reference: HeartRateReference) {
        val time = reference.measuredAtMillis ?: return
        dao.saveHeartRateReference(HeartRateReferenceEntity(reference.userKey, time, reference.restingHrBpm, reference.maxHrBpm,
            reference.restingHrSource?.name, reference.maxHrSource?.name, reference.verified, reference.applicablePopulation))
    }

    override suspend fun latestEligible(userKey: String, asOfMillis: Long): HeartRateReference? {
        val row = dao.heartRateReference(userKey, asOfMillis) ?: return null
        val result = HeartRateReference(row.userKey, row.restingHrBpm, row.maxHrBpm,
            row.restingHrSource?.let { runCatching { com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.valueOf(it) }.getOrNull() },
            row.maxHrSource?.let { runCatching { com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.valueOf(it) }.getOrNull() },
            row.measuredAtMillis, row.verified, row.applicablePopulation)
        return result.takeIf { it.eligible(asOfMillis) }
    }
    suspend fun saveCanonicalObservations(observations: List<PhysiologicalObservation<Double>>) {
        val rows = observations.distinctBy { it.observationId }.map { observation ->
            RawObservationEntity(observationId = observation.observationId, userKey = observation.userKey,
                metricKey = observation.metric.name, modalityKey = observation.modalityKey,
                valuePayload = gson.toJson(observation.value), unit = observation.unit,
                startTimeMillis = observation.startTimeMillis, endTimeMillis = observation.endTimeMillis,
                sourcePackage = observation.sourcePackage, sourceRecordId = observation.sourceRecordId,
                sourceDevice = observation.sourceDevice, isEstimatedBySource = observation.isEstimatedBySource,
                sourceQuality = observation.sourceQuality.name, importVersion = observation.importVersion,
                provenance = observation.provenance.name)
        }
        if (rows.isNotEmpty()) dao.insertRawObservations(rows)
    }

    suspend fun dailyStates(userKey: String = "local-profile"): List<PersistedDailyLoadState> =
        dao.dailyStates(userKey).map(DailyStateEntity::toDomain)
    fun observeDailyStates(userKey: String = "local-profile"): kotlinx.coroutines.flow.Flow<List<PersistedDailyLoadState>> =
        dao.observeDailyStates(userKey).map { rows -> rows.map(DailyStateEntity::toDomain) }

    suspend fun loadBaselines(userKey: String, metricKey: String, modalityKey: String, asOfMillis: Long): List<PersonalBaselineEntity> =
        dao.baselinesFor(userKey, metricKey, modalityKey, asOfMillis)

    suspend fun loadBaselineSnapshots(userKey: String, metricKey: String, modalityKey: String, asOfMillis: Long): List<com.jay.fitnessanctuary.domain.model.metric.PersonalBaselineSnapshot> =
        dao.baselinesFor(userKey, metricKey, modalityKey, asOfMillis).map { row ->
            com.jay.fitnessanctuary.domain.model.metric.PersonalBaselineSnapshot(row.metricKey, row.modalityKey,
                row.baselineMean, row.baselineScale, row.sampleCount, row.firstObservationMillis, row.lastObservationMillis,
                row.asOfTimestampMillis, row.parameterVersion)
        }

    suspend fun loadProfileSnapshot(profileId: String, asOfMillis: Long): ProfileSnapshot? =
        dao.profileSnapshots(profileId, asOfMillis).firstOrNull()?.let { row ->
            ProfileSnapshot(row.profileId, row.version, row.effectiveFromMillis, row.age, row.weightKg, row.heightCm,
                row.sexParameter)
        }

    suspend fun save(snapshot: AnalysisSnapshot, sourceSessions: List<WorkoutSession>) {
        val profileFingerprint = MessageDigest.getInstance("SHA-256")
            .digest(sourceSessions.map { "${it.age}:${it.weightKg}:${it.heightCm}:${it.isMale}" }.distinct().sorted().joinToString("|").toByteArray())
            .joinToString("") { "%02x".format(it) }
        val analyses = mutableListOf<SessionAnalysisEntity>()
        val profileSnapshots = sourceSessions.groupBy { listOf(it.age, it.weightKg, it.heightCm, it.isMale) }.map { (values, sessions) ->
            val serialized = values.joinToString(":")
            val version = MessageDigest.getInstance("SHA-256").digest(serialized.toByteArray()).joinToString("") { "%02x".format(it) }
            ProfileSnapshotEntity("local-profile", version, sessions.minOf { it.startTimeMillis },
                values[0] as Int?, values[1] as Float?, values[2] as Float?, (values[3] as Boolean?)?.let { if (it) "male" else "female" })
        }
        if (profileSnapshots.isNotEmpty()) dao.saveProfileSnapshots(profileSnapshots)
        val metricRows = mutableListOf<MetricEstimateEntity>()
        snapshot.sessionEstimates.forEach { (sessionId, estimates) ->
            analyses += SessionAnalysisEntity(
                sessionId = sessionId,
                algorithmVersion = snapshot.algorithmVersion,
                featureSchemaVersion = "1",
                profileFingerprint = profileFingerprint,
                analysisTimestampMillis = snapshot.asOfTimestampMillis,
                status = if (estimates.isEmpty()) "INSUFFICIENT_DATA" else "PROCESSED",
                analysisPayload = gson.toJson(estimates),
            )
            metricRows += estimates.mapIndexed { index, estimate ->
                MetricEstimateEntity(
                    estimateId = "$sessionId:${estimate.methodId}:$index:${snapshot.asOfTimestampMillis}",
                    ownerKey = sessionId,
                    metricKey = estimate.methodId,
                    value = estimate.value,
                    lowerBound = estimate.lowerBound,
                    upperBound = estimate.upperBound,
                    unit = estimate.unit,
                    status = estimate.status.name,
                    methodId = estimate.methodId,
                    methodVersion = estimate.methodVersion,
                    evidencePayload = gson.toJson(estimate.evidence),
                    qualityPayload = gson.toJson(estimate.signalQuality),
                    sufficiencyPayload = gson.toJson(estimate.dataSufficiency),
                    uncertaintyPayload = gson.toJson(estimate.uncertainty),
                    asOfTimestampMillis = estimate.asOfTimestampMillis,
                    inputFingerprint = estimate.inputFingerprint,
                    snapshotAsOfTimestampMillis = snapshot.asOfTimestampMillis,
                )
            }
        }
        val dailyRows = snapshot.channelStates.flatMap { (key, states) -> states.map { state ->
            DailyStateEntity(userKey = "local-profile", dayKey = LocalDate.ofEpochDay(state.day).toString(), timezoneId = snapshot.timezoneId,
                loadChannel = key.channel.name, modalityKey = key.modalityKey, asOfTimestampMillis = snapshot.asOfTimestampMillis,
                cardioLoadState = state.atl7, externalLoadState = state.dailyLoad,
                fitnessFatigueState = gson.toJson(mapOf("ctl28" to state.ctl28, "ctl42" to state.ctl42, "tsb" to state.tsb)),
                recoveryObservationState = "NO_VALIDATED_RECOVERY_OUTCOME", sourceCoverage = null,
                algorithmVersion = snapshot.algorithmVersion, inputFingerprint = snapshot.inputFingerprint,
                dailyLoad = state.dailyLoad, atl7 = state.atl7, ctl28 = state.ctl28, ctl42 = state.ctl42,
                tsb = state.tsb, acwr = state.acwr, observationStatus = state.status.name, initializing = state.initializing)
        } }.ifEmpty {
            // Keep an explicit version marker so a fresh empty/insufficient snapshot supersedes
            // older load rows instead of making the dashboard display stale history as current.
            listOf(DailyStateEntity(userKey = "local-profile",
                dayKey = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(snapshot.asOfTimestampMillis), ZoneId.of(snapshot.timezoneId)).toString(),
                timezoneId = snapshot.timezoneId, loadChannel = "NO_CHANNELS", modalityKey = "NONE",
                asOfTimestampMillis = snapshot.asOfTimestampMillis, cardioLoadState = null, externalLoadState = null,
                fitnessFatigueState = "{}", recoveryObservationState = "NO_VALIDATED_RECOVERY_OUTCOME", sourceCoverage = null,
                algorithmVersion = snapshot.algorithmVersion, inputFingerprint = snapshot.inputFingerprint,
                observationStatus = "UNKNOWN", initializing = true))
        }
        val localObservations = sourceSessions.flatMap(::physiologicalObservations)
        val storedObservations = dao.rawObservationsFor("local-profile", snapshot.asOfTimestampMillis).mapNotNull { row ->
            // Do not use an interval whose source evidence extends beyond this snapshot cutoff.
            if (row.endTimeMillis != null && row.endTimeMillis > snapshot.asOfTimestampMillis) return@mapNotNull null
            val metric = runCatching { ObservationMetric.valueOf(row.metricKey) }.getOrNull() ?: return@mapNotNull null
            val value = runCatching { gson.fromJson(row.valuePayload, Double::class.javaObjectType) }.getOrNull() ?: return@mapNotNull null
            PhysiologicalObservation(row.observationId, row.userKey, metric, value, row.unit, row.startTimeMillis, row.endTimeMillis,
                row.sourcePackage, row.sourceRecordId, row.sourceDevice, row.isEstimatedBySource,
                runCatching { SourceQuality.valueOf(row.sourceQuality) }.getOrDefault(SourceQuality.UNKNOWN), row.importVersion,
                row.modalityKey, runCatching { com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.valueOf(row.provenance) }.getOrDefault(com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.UNKNOWN))
        }
        // Prefer canonical source records, then collapse workout associations of the same
        // Health Connect observation by provider identity. Workout windows overlap by design.
        val observations = CanonicalObservationMapper.deduplicateObservations(storedObservations + localObservations)
        val baselineRows = observations.groupBy { it.metric to it.modalityKey }.mapNotNull { (key, values) ->
            val (metric, modality) = key
            val baseline = baselineEstimator.estimate(metric.name, modality, values, snapshot.asOfTimestampMillis,
                baselinePolicy.maximumAgeDays, userKey = "local-profile")
            val analysisZone = ZoneId.of(snapshot.timezoneId)
            val distinctDays = values.map { java.time.Instant.ofEpochMilli(it.startTimeMillis).atZone(analysisZone).toLocalDate() }.distinct().size
            if (!baselinePolicy.isUsable(baseline.sampleCount, distinctDays, baseline.lastObservationMillis, snapshot.asOfTimestampMillis)) return@mapNotNull null
            PersonalBaselineEntity("local-profile", baseline.metricKey, baseline.modalityKey, baseline.robustLocation, baseline.robustScale,
                baseline.sampleCount, baseline.firstObservationMillis, baseline.lastObservationMillis, null,
                "${baseline.parameterVersion}:${baselinePolicy.version}", baseline.asOfTimestampMillis,
                distinctDays)
        }
        dao.replaceSnapshot(sourceSessions.flatMap(::rawObservations), analyses, metricRows, dailyRows, baselineRows,
            userKey = "local-profile", asOfMillis = snapshot.asOfTimestampMillis)
    }

    suspend fun estimatesFor(ownerKey: String): List<MetricEstimateEntity> = dao.estimatesFor(ownerKey)

    private fun rawObservations(session: WorkoutSession): List<RawObservationEntity> = buildList {
        fun add(metric: String, value: Any, unit: String, timestamp: Long = session.startTimeMillis,
                endTimestamp: Long? = null, estimated: Boolean = false, sourceId: String? = session.sessionId) {
            this.add(RawObservationEntity(
                observationId = "${sourceId ?: session.sessionId}:$metric:$timestamp",
                userKey = "local-profile",
                metricKey = metric,
                modalityKey = session.workoutType.name,
                valuePayload = gson.toJson(value),
                unit = unit,
                startTimeMillis = timestamp,
                endTimeMillis = endTimestamp,
                sourcePackage = session.sourcePackage,
                sourceRecordId = sourceId,
                sourceDevice = null,
                isEstimatedBySource = estimated,
                sourceQuality = session.sensorQuality.name,
                importVersion = 1,
            ))
        }
        session.averageHeartRate?.let { add("heart_rate_summary", it, "bpm") }
        session.heartRateSamples.forEach { add("heart_rate", it.bpm, "bpm", it.timestampMillis) }
        session.distanceMeters?.let { add("distance", it, "m") }
        session.totalSteps?.let { add("steps", it, "count") }
        session.averagePowerWatts?.let { add("power", it, "W") }
        session.sleepHours?.let { add("sleep_duration", it, "h",
            session.sleepStartTimeMillis ?: session.startTimeMillis, session.sleepEndTimeMillis) }
        session.restingHeartRate?.let { add("resting_heart_rate", it, "bpm", estimated = session.isRestingHrEstimated) }
        if (session.hrvObservations.isNotEmpty()) {
            session.hrvObservations.forEach { observation ->
                add("hrv_rmssd", observation.rmssdMillis, "ms", observation.timestampMillis,
                    estimated = session.isHrvEstimated, sourceId = observation.sourceRecordId ?: session.sessionId)
            }
        } else {
            session.hrvRmssd?.let { add("hrv_rmssd", it, "ms",
                session.hrvObservationTimeMillis ?: session.startTimeMillis, estimated = session.isHrvEstimated) }
        }
    }

    private fun physiologicalObservations(session: WorkoutSession): List<PhysiologicalObservation<Double>> = buildList {
        fun add(metric: ObservationMetric, value: Float?, timestamp: Long, end: Long? = null,
                estimated: Boolean = false, sourceId: String? = session.sessionId) {
            value?.takeIf { it.isFinite() }?.let {
                this.add(PhysiologicalObservation("${sourceId ?: session.sessionId}:${metric.name}:$timestamp", "local-profile", metric,
                    it.toDouble(), "", timestamp, end, session.sourcePackage, sourceId,
                    isEstimatedBySource = estimated, sourceQuality = SourceQuality.UNKNOWN,
                    provenance = if (sourceId != null && session.sourcePackage != null) com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.DIRECT_HEALTH_CONNECT else com.jay.fitnessanctuary.domain.model.observation.MeasurementProvenance.UNKNOWN,
                modalityKey = when (metric) {
                    ObservationMetric.HRV_RMSSD -> "DAILY_AUTONOMIC"
                    ObservationMetric.RESTING_HEART_RATE -> "DAILY_RESTING"
                    ObservationMetric.SLEEP_DURATION -> "NIGHTLY_SLEEP"
                    else -> session.workoutType.name
                }))
            }
        }
        if (session.hrvObservations.isNotEmpty()) {
            session.hrvObservations.forEach { observation ->
                add(ObservationMetric.HRV_RMSSD, observation.rmssdMillis, observation.timestampMillis,
                    estimated = session.isHrvEstimated, sourceId = observation.sourceRecordId ?: session.sessionId)
            }
        } else {
            add(ObservationMetric.HRV_RMSSD, session.hrvRmssd, session.hrvObservationTimeMillis ?: session.startTimeMillis,
                estimated = session.isHrvEstimated)
        }
        add(ObservationMetric.RESTING_HEART_RATE, session.restingHeartRate?.toFloat(), session.restingHeartRateObservationTimeMillis ?: session.startTimeMillis,
            estimated = session.isRestingHrEstimated)
        // Sleep baselines are sourced only from canonical sleep-stage observations. A workout's
        // legacy sleep summary has no source record ID and may be associated with many sessions.
    }
}

private fun DailyStateEntity.toDomain() = PersistedDailyLoadState(dayKey, timezoneId, loadChannel, modalityKey,
    asOfTimestampMillis, cardioLoadState, externalLoadState, fitnessFatigueState, recoveryObservationState,
    sourceCoverage, algorithmVersion, inputFingerprint, dailyLoad, atl7, ctl28, ctl42, tsb, acwr,
    observationStatus, initializing)
