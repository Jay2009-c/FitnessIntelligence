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
import com.jay.fitnessanalyzer.domain.physiology.hr.HeartRateFeatureCalculator
import java.security.MessageDigest

/** Deterministic first-pass analysis. Every session is assessed using only its own as-of inputs. */
class AnalyzeTrainingStateUseCase {
    companion object {
        const val ALGORITHM_VERSION = "1.0.0"
        private const val MILLIS_PER_DAY = 86_400_000L
    }

    fun analyze(sourceSessions: List<WorkoutSession>, asOfTimestampMillis: Long): AnalysisSnapshot {
        val sessions = sourceSessions.asSequence()
            .filter { it.startTimeMillis <= asOfTimestampMillis && it.endTimeMillis <= asOfTimestampMillis }
            .sortedWith(compareBy<WorkoutSession> { it.startTimeMillis }.thenBy { it.sessionId })
            .toList()
        val estimates = linkedMapOf<String, List<MetricEstimate<Double>>>()
        val dailyCardio = sortedMapOf<Long, Double>()
        val dailyExternal = sortedMapOf<Long, Double>()

        sessions.forEach { session ->
            val weightedHr = HeartRateFeatureCalculator.timeWeightedAverage(session.heartRateSamples,
                session.startTimeMillis, session.endTimeMillis)
            val hr = weightedHr?.bpm ?: session.averageHeartRate?.takeIf { it.isFinite() && it in 25f..240f }?.toDouble()
            // WorkoutSession has no max-HR provenance field. Legacy values may be age-derived,
            // so they are not eligible inputs for a personal Banister load estimate.
            val trimp: Double? = null
            val distanceKm = session.distanceMeters?.takeIf { it.isFinite() && it >= 0f }?.div(1000.0)
            val day = Math.floorDiv(session.startTimeMillis, MILLIS_PER_DAY)
            if (trimp != null) dailyCardio[day] = (dailyCardio[day] ?: 0.0) + trimp
            session.distanceMeters?.takeIf { it.isFinite() && it >= 0f }?.let {
                dailyExternal[day] = (dailyExternal[day] ?: 0.0) + it / 1000.0
            }
            estimates[session.sessionId] = listOf(
                estimate(session, "average_heart_rate", hr, "bpm", if (weightedHr != null) "time_weighted_average_hr" else "source_hr_summary", hr != null,
                    maxOf(session.heartRateSamples.size, if (hr != null) 1 else 0), "NO_VALID_HEART_RATE"),
                estimate(session, "banister_trimp", trimp, "AU", "banister_trimp", trimp != null,
                    session.heartRateSamples.size, "NO_PROVENANCE_FOR_REQUIRED_HR_PARAMETERS"),
                estimate(session, "observed_distance", distanceKm,
                    "km", "source_distance", distanceKm != null, 1, "NO_OBSERVED_DISTANCE"),
            )
        }
        val fingerprint = fingerprint(sessions)
        val state = LoadStateCalculator.calculate(dailyCardio)
        return AnalysisSnapshot(ALGORITHM_VERSION, asOfTimestampMillis, fingerprint, estimates,
            state.associate { it.day to it.dailyLoad }, dailyExternal, state)
    }

    private fun estimate(session: WorkoutSession, key: String, value: Double?, unit: String, method: String,
                         sufficient: Boolean, count: Int, reason: String): MetricEstimate<Double> {
        val status = when {
            value == null -> EstimateStatus.INSUFFICIENT_DATA
            key == "observed_distance" || key == "average_heart_rate" -> EstimateStatus.MEASURED
            else -> EstimateStatus.CALCULATED
        }
        return MetricEstimate(value, unit = unit, status = status, methodId = method, methodVersion = "1",
            evidence = if (value == null) emptyList() else listOf(MetricEvidence("session:${session.sessionId}",
                if (status == EstimateStatus.MEASURED) EvidenceLevel.OBSERVED_WEARABLE else EvidenceLevel.OBSERVED_WEARABLE)),
            signalQuality = QualityAssessment(count, count, session.durationSeconds * 1000L, null),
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
                append(':').append(session.age).append(':').append(session.weightKg).append(':').append(session.heightCm).append(':').append(session.isMale)
                session.heartRateSamples.forEach { append(':').append(it.timestampMillis).append('/').append(it.bpm).append('/').append(it.confidence) }
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
