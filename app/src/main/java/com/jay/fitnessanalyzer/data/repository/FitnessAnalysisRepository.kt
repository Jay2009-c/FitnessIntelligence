package com.jay.fitnessanalyzer.data.repository

import com.google.gson.Gson
import com.jay.fitnessanalyzer.data.local.DailyStateEntity
import com.jay.fitnessanalyzer.data.local.FitnessAnalysisDao
import com.jay.fitnessanalyzer.data.local.MetricEstimateEntity
import com.jay.fitnessanalyzer.data.local.PersonalBaselineEntity
import com.jay.fitnessanalyzer.data.local.RawObservationEntity
import com.jay.fitnessanalyzer.data.local.SessionAnalysisEntity
import com.jay.fitnessanalyzer.domain.model.state.AnalysisSnapshot
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.observation.ObservationMetric
import com.jay.fitnessanalyzer.domain.model.observation.PhysiologicalObservation
import com.jay.fitnessanalyzer.domain.model.observation.SourceQuality
import com.jay.fitnessanalyzer.domain.personalization.BaselineUpdatePolicy
import com.jay.fitnessanalyzer.domain.personalization.PersonalBaselineEstimator
import java.time.LocalDate
import java.time.ZoneId
import java.security.MessageDigest

/** Persists a versioned deterministic snapshot without promoting legacy cached metrics. */
class FitnessAnalysisRepository(
    private val dao: FitnessAnalysisDao,
    private val gson: Gson = Gson(),
    private val baselineEstimator: PersonalBaselineEstimator = PersonalBaselineEstimator(),
    private val baselinePolicy: BaselineUpdatePolicy = BaselineUpdatePolicy(),
) {
    suspend fun save(snapshot: AnalysisSnapshot, sourceSessions: List<WorkoutSession>) {
        val profileFingerprint = MessageDigest.getInstance("SHA-256")
            .digest(sourceSessions.map { "${it.age}:${it.weightKg}:${it.heightCm}:${it.isMale}" }.distinct().sorted().joinToString("|").toByteArray())
            .joinToString("") { "%02x".format(it) }
        val analyses = mutableListOf<SessionAnalysisEntity>()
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
                    estimateId = "$sessionId:${estimate.methodId}:$index",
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
                )
            }
        }
        val loadStatesByDay = snapshot.dailyLoadStates.associateBy { it.day }
        val dailyRows = (snapshot.dailyCardioLoad.keys + snapshot.dailyExternalLoad.keys).distinct().sorted().map { day ->
            val state = loadStatesByDay[day]
            val dayKey = LocalDate.ofEpochDay(day).toString()
            DailyStateEntity(
                dayKey = dayKey,
                timezoneId = ZoneId.systemDefault().id,
                asOfTimestampMillis = snapshot.asOfTimestampMillis,
                cardioLoadState = snapshot.dailyCardioLoad[day]?.let { state?.atl7 },
                externalLoadState = snapshot.dailyExternalLoad[day],
                fitnessFatigueState = gson.toJson(state?.let { mapOf("ctl28" to it.ctl28, "ctl42" to it.ctl42, "tsb" to it.tsb) }.orEmpty()),
                recoveryObservationState = "NO_VALIDATED_RECOVERY_OUTCOME",
                sourceCoverage = null,
                algorithmVersion = snapshot.algorithmVersion,
                inputFingerprint = snapshot.inputFingerprint,
            )
        }
        val observations = sourceSessions.flatMap(::physiologicalObservations)
        val baselineRows = observations.groupBy { it.metric to it.modalityKey }.mapNotNull { (key, values) ->
            val (metric, modality) = key
            val baseline = baselineEstimator.estimate(metric.name, modality, values, snapshot.asOfTimestampMillis,
                baselinePolicy.maximumAgeDays)
            if (!baselinePolicy.isUsable(baseline.sampleCount, baseline.lastObservationMillis, snapshot.asOfTimestampMillis)) return@mapNotNull null
            PersonalBaselineEntity(baseline.metricKey, baseline.modalityKey, baseline.robustLocation, baseline.robustScale,
                baseline.sampleCount, baseline.firstObservationMillis, baseline.lastObservationMillis, 1.0,
                "${baseline.parameterVersion}:${baselinePolicy.version}", baseline.asOfTimestampMillis)
        }
        dao.replaceSnapshot(sourceSessions.flatMap(::rawObservations), analyses, metricRows, dailyRows, baselineRows)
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
                    modalityKey = session.workoutType.name))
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
        add(ObservationMetric.RESTING_HEART_RATE, session.restingHeartRate?.toFloat(), session.startTimeMillis,
            estimated = session.isRestingHrEstimated)
        add(ObservationMetric.SLEEP_DURATION, session.sleepHours,
            session.sleepStartTimeMillis ?: session.startTimeMillis, session.sleepEndTimeMillis)
    }
}
