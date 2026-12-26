package com.jay.fitnessanalyzer.domain.physiology.vo2

data class Vo2State(val value: Double, val variance: Double, val asOfTimestampMillis: Long, val methodId: String,
    val lastProcessedObservationId: String? = null, val sourceRecordId: String? = null)

/** Applies only an eligible independent observation; elapsed time alone never decays VO2 state. */
object Vo2StateUpdater {
    fun update(previous: Vo2State?, observation: Double?, observationVariance: Double?, timestampMillis: Long, methodId: String,
               observationId: String? = null, sourceRecordId: String? = null): Vo2State? {
        val value = observation?.takeIf { it.isFinite() && it in 10.0..100.0 } ?: return previous
        val variance = observationVariance?.takeIf { it.isFinite() && it > 0.0 } ?: return previous
        if (previous == null) return Vo2State(value, variance, timestampMillis, methodId, observationId, sourceRecordId)
        if ((observationId != null && observationId == previous.lastProcessedObservationId) ||
            (sourceRecordId != null && sourceRecordId == previous.sourceRecordId)) return previous
        if (timestampMillis <= previous.asOfTimestampMillis || !previous.variance.isFinite() || previous.variance <= 0.0) return previous
        val gain = previous.variance / (previous.variance + variance)
        return Vo2State(previous.value + gain * (value - previous.value), (1.0 - gain) * previous.variance, timestampMillis, methodId, observationId, sourceRecordId)
    }
}
