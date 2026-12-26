package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.metric.EstimateStatus
import com.jay.fitnessanalyzer.domain.model.metric.EvidenceLevel
import com.jay.fitnessanalyzer.domain.model.metric.MetricEstimate
import com.jay.fitnessanalyzer.domain.model.metric.MetricEvidence
import com.jay.fitnessanalyzer.domain.model.quality.QualityAssessment
import com.jay.fitnessanalyzer.domain.model.quality.SufficiencyAssessment
import com.jay.fitnessanalyzer.domain.model.quality.UncertaintyAssessment
import com.jay.fitnessanalyzer.domain.model.state.AnalysisSnapshot
import com.jay.fitnessanalyzer.domain.physiology.load.LoadStateCalculator
import com.jay.fitnessanalyzer.domain.physiology.load.*
import com.jay.fitnessanalyzer.domain.model.HeartRateReference
import com.jay.fitnessanalyzer.domain.model.metric.PersonalBaselineSnapshot
import com.jay.fitnessanalyzer.domain.time.AnalysisTimePolicy
import com.jay.fitnessanalyzer.domain.physiology.hr.HeartRateFeatureCalculator
import com.jay.fitnessanalyzer.domain.physiology.hr.HeartRateZoneCalculator
import com.jay.fitnessanalyzer.domain.physiology.load.EdwardsTrimpCalculator
import com.jay.fitnessanalyzer.domain.quality.ObservationCoverage
import java.security.MessageDigest

/** Deterministic first-pass analysis. Every session is assessed using only its own as-of inputs. */
class AnalyzeTrainingStateUseCase {
    companion object {
        const val ALGORITHM_VERSION = "1.1.0"
    }

    fun analyze(sourceSessions: List<WorkoutSession>, asOfTimestampMillis: Long, heartRateReference: HeartRateReference? = null,
                timePolicy: AnalysisTimePolicy = AnalysisTimePolicy(java.time.ZoneId.systemDefault().id),
                completeDays: Set<Long> = emptySet(),
                availableBaselines: List<PersonalBaselineSnapshot> = emptyList()): AnalysisSnapshot {
        val sessions = sourceSessions.asSequence()
            .filter { it.startTimeMillis <= asOfTimestampMillis && it.endTimeMillis <= asOfTimestampMillis }
            .sortedWith(compareBy<WorkoutSession> { it.startTimeMillis }.thenBy { it.sessionId })
            .toList()
        val estimates = linkedMapOf<String, List<MetricEstimate<Double>>>()
        val dailyCardio = sortedMapOf<Long, Double>()
        val dailyExternal = sortedMapOf<Long, Double>()
        val byChannel = mutableMapOf<LoadChannelKey, MutableMap<Long, Double>>()

        sessions.forEach { session ->
            val coverage = ObservationCoverage.fromHeartRate(session.heartRateSamples, session.startTimeMillis, session.endTimeMillis)
            val weightedHrCandidate = HeartRateFeatureCalculator.timeWeightedAverage(session.heartRateSamples,
                session.startTimeMillis, session.endTimeMillis)
            val weightedHr = weightedHrCandidate?.takeIf { it.coverageRatio >= 0.5 }
            val sourceAverageHr = session.averageHeartRate?.takeIf { it.isFinite() && it in 25f..240f }
            val hr = weightedHr?.bpm ?: sourceAverageHr?.toDouble()
            // WorkoutSession has no max-HR provenance field. Legacy values may be age-derived,
            // so they are not eligible inputs for a personal Banister load estimate.
            val eligibleReference = heartRateReference?.takeIf { it.userKey == "local-profile" && it.eligible(session.endTimeMillis) }
            val trimp = eligibleReference?.let { ref -> BanisterTrimpCalculator.calculate(session.heartRateSamples, session.durationSeconds,
                ref.restingHrBpm!!, ref.maxHrBpm!!, when (ref.applicablePopulation) { "adult_conventional_banister_male" -> true; "adult_conventional_banister_female" -> false; else -> null },
                session.startTimeMillis, session.endTimeMillis) }
            val distanceKm = session.distanceMeters?.takeIf { it.isFinite() && it >= 0f }?.div(1000.0)
            val day = timePolicy.dayKey(session.startTimeMillis)
            if (trimp != null) {
                dailyCardio[day] = (dailyCardio[day] ?: 0.0) + trimp
                val key = LoadChannelKey(LoadChannel.BANISTER_TRIMP, session.workoutType.name)
                byChannel.getOrPut(key) { sortedMapOf() }[day] = (byChannel[key]?.get(day) ?: 0.0) + trimp
            }
            eligibleReference?.let { ref ->
                HeartRateZoneCalculator.calculate(session.heartRateSamples, ref.restingHrBpm!!, ref.maxHrBpm!!,
                    session.startTimeMillis, session.endTimeMillis)?.let { zones ->
                    val load = EdwardsTrimpCalculator.calculate(zones)
                    val key = LoadChannelKey(LoadChannel.EDWARDS_TRIMP, session.workoutType.name)
                    byChannel.getOrPut(key) { sortedMapOf() }[day] = (byChannel[key]?.get(day) ?: 0.0) + load
                }
            }
            SessionRpeLoadCalculator.calculate(session.durationSeconds / 60.0, session.sessionRpeCr10?.toDouble())?.let { load ->
                val key = LoadChannelKey(LoadChannel.SESSION_RPE, session.workoutType.name)
                byChannel.getOrPut(key) { sortedMapOf() }[day] = (byChannel[key]?.get(day) ?: 0.0) + load
            }
            session.distanceMeters?.takeIf { it.isFinite() && it >= 0f }?.let {
                dailyExternal[day] = (dailyExternal[day] ?: 0.0) + it / 1000.0
                val channel = if (session.workoutType == com.jay.fitnessanalyzer.domain.model.WorkoutType.CYCLING) LoadChannel.CYCLING_DISTANCE else LoadChannel.RUNNING_DISTANCE
                val key = LoadChannelKey(channel, session.workoutType.name)
                byChannel.getOrPut(key) { sortedMapOf() }[day] = (byChannel[key]?.get(day) ?: 0.0) + it / 1000.0
            }
            val hrvEstimate = hrvDeviationEstimate(session, availableBaselines)
            estimates[session.sessionId] = listOfNotNull(
                estimate(session, "average_heart_rate", hr, "bpm", if (weightedHr != null) "time_weighted_average_hr" else "source_hr_summary", hr != null,
                    maxOf(coverage.validSampleCount, if (sourceAverageHr != null) 1 else 0), "NO_VALID_HEART_RATE",
                    if (weightedHr != null) coverage else coverage.copy(coveredDurationMillis = 0L, coverageRatio = 0.0)),
                estimate(session, "banister_trimp", trimp, "AU", "banister_trimp", trimp != null,
                    session.heartRateSamples.size, "NO_PROVENANCE_FOR_REQUIRED_HR_PARAMETERS"),
                estimate(session, "observed_distance", distanceKm,
                    "km", "source_distance", distanceKm != null, 1, "NO_OBSERVED_DISTANCE"),
                hrvEstimate,
            )
        }
        val fingerprint = fingerprint(sessions)
        if (dailyCardio.isNotEmpty()) {
            val lastDay = timePolicy.dayKey(asOfTimestampMillis)
            val firstDay = dailyCardio.keys.min()
            if (lastDay >= firstDay) (firstDay..lastDay).forEach { dailyCardio.putIfAbsent(it, 0.0) }
        }
        val state = LoadStateCalculator.calculate(dailyCardio)
        val channelStates = byChannel.mapValues { (_, loads) ->
            val mapped = (loads.keys.min()..maxOf(loads.keys.max(), timePolicy.dayKey(asOfTimestampMillis))).associateWith { day ->
                loads[day]?.let { StatusAwareDailyLoad(it, DailyObservationStatus.COMPLETE_WITH_LOAD) }
                    ?: if (day in completeDays) StatusAwareDailyLoad(0.0, DailyObservationStatus.COMPLETE_NO_WORKOUT)
                    else StatusAwareDailyLoad(null, DailyObservationStatus.UNKNOWN)
            }
            LoadStateCalculator.calculateStatusAware(mapped, "")
        }
        return AnalysisSnapshot(ALGORITHM_VERSION, asOfTimestampMillis, fingerprint, estimates,
            state.associate { it.day to it.dailyLoad }, dailyExternal, state, channelStates,
            availableBaselines.filter { it.asOfTimestampMillis <= asOfTimestampMillis })
    }

    private fun hrvDeviationEstimate(session: WorkoutSession, baselines: List<PersonalBaselineSnapshot>): MetricEstimate<Double>? {
        val raw = session.hrvObservations.filter { it.timestampMillis <= session.endTimeMillis && it.rmssdMillis.isFinite() && it.rmssdMillis > 0 }
            .maxByOrNull { it.timestampMillis }?.rmssdMillis?.toDouble()
            ?: session.hrvRmssd?.toDouble()?.takeIf { it.isFinite() && it > 0 && (session.hrvObservationTimeMillis ?: Long.MAX_VALUE) <= session.endTimeMillis }
            ?: return null
        val baseline = baselines.asSequence().filter { it.metricKey == "HRV_RMSSD" && it.modalityKey == "DAILY_AUTONOMIC" &&
            it.asOfTimestampMillis <= session.endTimeMillis && it.lastObservationMillis != null && it.lastObservationMillis <= session.endTimeMillis &&
            it.sampleCount >= 3 && it.robustLocation != null && it.robustScale != null && it.robustScale > 0 }
            .maxByOrNull { it.asOfTimestampMillis } ?: return null
        val z = (raw - baseline.robustLocation!!) / baseline.robustScale!!
        val estimate = estimate(session, "hrv_personal_mad_z", z, "z", "personal_hrv_mad_z_v1:${baseline.parameterVersion}", true,
            baseline.sampleCount, "NO_ELIGIBLE_HRV_BASELINE")
        val derivedFingerprint = fingerprint(listOf(session)) + ":baseline:${baseline.asOfTimestampMillis}:${baseline.parameterVersion}"
        return estimate.copy(inputFingerprint = derivedFingerprint, evidence = estimate.evidence + MetricEvidence(
            "baseline:${baseline.metricKey}:${baseline.modalityKey}:${baseline.asOfTimestampMillis}:${baseline.parameterVersion}",
            EvidenceLevel.PERSONAL_LONGITUDINAL))
    }

    private fun estimate(session: WorkoutSession, key: String, value: Double?, unit: String, method: String,
                         sufficient: Boolean, count: Int, reason: String,
                         quality: QualityAssessment = QualityAssessment(count, count, 0L, 0.0)): MetricEstimate<Double> {
        val status = when {
            value == null -> EstimateStatus.INSUFFICIENT_DATA
            key == "observed_distance" || key == "average_heart_rate" -> EstimateStatus.MEASURED
            else -> EstimateStatus.CALCULATED
        }
        return MetricEstimate(value, unit = unit, status = status, methodId = method, methodVersion = "1",
            evidence = if (value == null) emptyList() else listOf(MetricEvidence("session:${session.sessionId}",
                if (status == EstimateStatus.MEASURED) EvidenceLevel.OBSERVED_WEARABLE else EvidenceLevel.OBSERVED_WEARABLE)),
            signalQuality = quality,
            dataSufficiency = SufficiencyAssessment(sufficient, count, if (key == "average_heart_rate") 1 else 1,
                if (sufficient) null else reason), uncertainty = UncertaintyAssessment(),
            asOfTimestampMillis = session.endTimeMillis, inputFingerprint = fingerprint(listOf(session)),
            explanationCode = if (value == null) reason else null)
    }

    private fun fingerprint(sessions: List<WorkoutSession>): String {
        val source = sessions.joinToString("|") { session ->
            buildString {
                append(session.sessionId).append(':').append(session.startTimeMillis).append(':').append(session.endTimeMillis)
                append(':').append(session.distanceMeters).append(':').append(session.averageHeartRate)
                append(':').append(session.restingHeartRate).append(':').append(session.estimatedMaxHeartRate)
                append(':').append(session.hrvObservationTimeMillis).append(':').append(session.sleepStartTimeMillis).append(':').append(session.sleepEndTimeMillis)
                session.hrvObservations.forEach { append(':').append(it.timestampMillis).append('/').append(it.rmssdMillis).append('/').append(it.sourceRecordId) }
                append(':').append(session.age).append(':').append(session.weightKg).append(':').append(session.heightCm).append(':').append(session.isMale)
                session.heartRateSamples.forEach { append(':').append(it.timestampMillis).append('/').append(it.bpm).append('/').append(it.confidence) }
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
