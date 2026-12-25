package com.jay.fitnessanalyzer.data.repository

import com.google.gson.Gson
import com.jay.fitnessanalyzer.data.local.DailyStateEntity
import com.jay.fitnessanalyzer.data.local.FitnessAnalysisDao
import com.jay.fitnessanalyzer.data.local.MetricEstimateEntity
import com.jay.fitnessanalyzer.data.local.RawObservationEntity
import com.jay.fitnessanalyzer.data.local.SessionAnalysisEntity
import com.jay.fitnessanalyzer.domain.model.state.AnalysisSnapshot
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import java.time.LocalDate
import java.security.MessageDigest

/** Persists a versioned deterministic snapshot without promoting legacy cached metrics. */
class FitnessAnalysisRepository(
    private val dao: FitnessAnalysisDao,
    private val gson: Gson = Gson(),
) {
    suspend fun save(snapshot: AnalysisSnapshot, sourceSessions: List<WorkoutSession>) {
        val profileFingerprint = MessageDigest.getInstance("SHA-256")
            .digest(sourceSessions.map { "${it.age}:${it.weightKg}:${it.heightCm}:${it.isMale}" }.distinct().sorted().joinToString("|").toByteArray())
            .joinToString("") { "%02x".format(it) }
        dao.insertRawObservations(sourceSessions.flatMap(::rawObservations))
        snapshot.sessionEstimates.forEach { (sessionId, estimates) ->
            dao.saveSessionAnalysis(SessionAnalysisEntity(
                sessionId = sessionId,
                algorithmVersion = snapshot.algorithmVersion,
                featureSchemaVersion = "1",
                profileFingerprint = profileFingerprint,
                analysisTimestampMillis = snapshot.asOfTimestampMillis,
                status = if (estimates.isEmpty()) "INSUFFICIENT_DATA" else "PROCESSED",
                analysisPayload = gson.toJson(estimates),
            ))
            dao.saveMetricEstimates(estimates.mapIndexed { index, estimate ->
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
            })
        }
        dao.saveDailyStates(snapshot.dailyLoadStates.map { state ->
            val dayKey = LocalDate.ofEpochDay(state.day).toString()
            DailyStateEntity(
                dayKey = dayKey,
                timezoneId = "UTC",
                asOfTimestampMillis = snapshot.asOfTimestampMillis,
                cardioLoadState = state.atl7,
                externalLoadState = snapshot.dailyExternalLoad[state.day],
                fitnessFatigueState = gson.toJson(mapOf("ctl28" to state.ctl28, "ctl42" to state.ctl42, "tsb" to state.tsb)),
                recoveryObservationState = "NO_VALIDATED_RECOVERY_OUTCOME",
                sourceCoverage = null,
                algorithmVersion = snapshot.algorithmVersion,
                inputFingerprint = snapshot.inputFingerprint,
            )
        })
    }

    suspend fun estimatesFor(ownerKey: String): List<MetricEstimateEntity> = dao.estimatesFor(ownerKey)

    private fun rawObservations(session: WorkoutSession): List<RawObservationEntity> = buildList {
        fun add(metric: String, value: Any, unit: String, timestamp: Long = session.startTimeMillis, estimated: Boolean = false) {
            add(RawObservationEntity(
                observationId = "${session.sessionId}:$metric:$timestamp",
                userKey = "local-profile",
                metricKey = metric,
                valuePayload = gson.toJson(value),
                unit = unit,
                startTimeMillis = timestamp,
                endTimeMillis = null,
                sourcePackage = session.sourcePackage,
                sourceRecordId = session.sessionId,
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
        session.sleepHours?.let { add("sleep_duration", it, "h") }
        session.restingHeartRate?.let { add("resting_heart_rate", it, "bpm", estimated = session.isRestingHrEstimated) }
        session.hrvRmssd?.let { add("hrv_rmssd", it, "ms", estimated = session.isHrvEstimated) }
    }
}
