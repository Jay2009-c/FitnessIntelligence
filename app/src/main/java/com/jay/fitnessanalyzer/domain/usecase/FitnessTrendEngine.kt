package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.DailyFitnessSnapshot
import com.jay.fitnessanalyzer.domain.model.EfficiencyPoint
import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.WorkoutType
import com.jay.fitnessanalyzer.domain.physiology.load.LoadStateCalculator
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlin.math.sqrt

class FitnessTrendEngine {

    /**
     * Single-pass O(N + D) calculation of daily fitness and load metrics from the first
     * recorded session up to [untilTimestamp] using local-timezone calendar days.
     */
    fun calculateDailyHistory(
        sessions: List<WorkoutSession>,
        untilTimestamp: Long = System.currentTimeMillis()
    ): List<DailyFitnessSnapshot> {
        val validSessions = sessions
            .filter { it.startTimeMillis <= untilTimestamp }
            .sortedBy { it.startTimeMillis }
        if (validSessions.isEmpty()) return emptyList()

        val firstDay = TrainingDataUtils.toLocalEpochDay(validSessions.first().startTimeMillis)
        val today = maxOf(
            TrainingDataUtils.toLocalEpochDay(untilTimestamp),
            TrainingDataUtils.toLocalEpochDay(validSessions.last().startTimeMillis)
        )

        val daily = validSessions.groupBy { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }
            .mapValues { (_, rows) -> rows.sumOf { (it.banisterTrimp ?: it.trimpScore ?: 0f).toDouble() } }
            .toMutableMap()
        for (day in firstDay..today) daily.putIfAbsent(day, 0.0)
        val states = LoadStateCalculator.calculate(daily)
        val ctlHistory = ArrayDeque<Float>(14)
        return states.map { state ->
            val ctl = state.ctl42.toFloat()
            if (ctlHistory.size == 14) ctlHistory.removeFirst()
            ctlHistory.addLast(ctl)
            val recent = (maxOf(firstDay, state.day - 6)..state.day).map { daily[it] ?: 0.0 }
            val mean = recent.average()
            val sd = sqrt(recent.map { (it - mean) * (it - mean) }.average())
            val monotony = if (mean > 0.0 && sd > 0.0) (mean / sd).toFloat().coerceAtMost(5f) else 0f
            val fitness = FitnessMetrics(ctl, state.ctl28.toFloat(), state.atl7.toFloat(), state.tsb.toFloat(), calculateIndexedSlope(ctlHistory.toList()))
            // Keep the historical ACWR plot stable during cold start, but treat this as a
            // damped visualization only; it is not a safety or injury-risk threshold.
            val maturity = ((state.day - firstDay + 1L) / 21.0).coerceIn(0.0, 1.0)
            val acwr = if (state.ctl28 > 0.0) (state.atl7 / state.ctl28 * maturity).toFloat() else 0f
            val load = LoadMetrics(state.atl7.toFloat(), ctl, acwr,
                monotony, (recent.sum() * monotony).toFloat())
            DailyFitnessSnapshot(state.day, TrainingDataUtils.localDayStartMillis(state.day), state.dailyLoad.toFloat(), fitness, load)
        }
    }

    fun calculateFitnessMetrics(
        sessions: List<WorkoutSession>,
        untilTimestamp: Long = System.currentTimeMillis()
    ): FitnessMetrics {
        return calculateDailyHistory(sessions, untilTimestamp).lastOrNull()?.fitness
            ?: FitnessMetrics(0f, 0f, 0f, 0f)
    }

    fun getDecayedVo2Max(
        sessions: List<WorkoutSession>,
        atTimestamp: Long = System.currentTimeMillis()
    ): Float {
        val highQualitySessions = sessions.filter {
            it.startTimeMillis <= atTimestamp &&
                (it.workoutType == WorkoutType.RUNNING ||
                    it.workoutType == WorkoutType.TREADMILL ||
                    it.workoutType == WorkoutType.CYCLING ||
                    it.workoutType == WorkoutType.WALKING) &&
                it.durationSeconds >= 600 &&
                (it.estimatedVo2Max ?: 0f) > 0f
        }.sortedByDescending { it.startTimeMillis }

        // Return the latest eligible estimate unchanged. No unvalidated detraining decay.
        return highQualitySessions.firstOrNull()?.estimatedVo2Max ?: 0f
    }

    fun calculateEfficiencyTrend(sessions: List<WorkoutSession>): List<EfficiencyPoint> {
        return sessions
            .filter { TrainingDataUtils.isActualWorkout(it) }
            .sortedBy { it.startTimeMillis }
            .mapNotNull { session ->
                val ef = session.aerobicEfficiency?.takeIf { it > 0f } ?: run {
                    val hr = session.averageHeartRate ?: return@mapNotNull null
                    val pace = session.averagePaceMinPerKm ?: return@mapNotNull null
                    if (pace <= 0f || hr <= 0f) return@mapNotNull null
                    (1000f / pace) / hr
                }
                EfficiencyPoint(
                    timestampMillis = session.startTimeMillis,
                    efficiencyFactor = ef
                )
            }
    }

    /**
     * Calculates rolling 14-day efficiency slope per day using actual elapsed timestamps.
     */
    fun calculateEfficiencyDecay(sessions: List<WorkoutSession>, atTimestamp: Long): Float {
        val cutoff = atTimestamp - TimeUnit.DAYS.toMillis(14)
        val dayMillis = TimeUnit.DAYS.toMillis(1).toDouble()
        val points = sessions
            .filter { TrainingDataUtils.isActualWorkout(it) && it.startTimeMillis in cutoff..atTimestamp }
            .sortedBy { it.startTimeMillis }
            .mapNotNull { s ->
                val ef = s.aerobicEfficiency?.takeIf { it > 0f } ?: run {
                    val hr = s.averageHeartRate ?: return@mapNotNull null
                    val pace = s.averagePaceMinPerKm ?: return@mapNotNull null
                    if (pace <= 0f || hr <= 0f) return@mapNotNull null
                    (1000f / pace) / hr
                }
                val dayX = (s.startTimeMillis - cutoff) / dayMillis
                dayX to ef.toDouble()
            }
        return calculateLinearSlope(points)
    }

    /**
     * Calculates 7-day autonomic instability (HRV StdDev) from actual measured HRV entries.
     */
    fun calculateAutonomicInstability(sessions: List<WorkoutSession>, atTimestamp: Long): Float {
        val cutoff = atTimestamp - TimeUnit.DAYS.toMillis(7)
        val hrvValues = sessions
            .filter { !it.isHrvEstimated && it.startTimeMillis in cutoff..atTimestamp }
            .mapNotNull { it.hrvRmssd?.takeIf { v -> v.isFinite() && v > 0f } }

        if (hrvValues.size < 2) return 0f
        val mean = hrvValues.average()
        return sqrt(hrvValues.map { (it - mean).pow(2.0) }.average()).toFloat()
    }

    /**
     * Calculates daily load jump relative to the trailing 6-day daily mean load.
     */
    fun calculateLoadJump(sessions: List<WorkoutSession>, atTimestamp: Long): Float {
        val targetDay = TrainingDataUtils.toLocalEpochDay(atTimestamp)
        val startDay = targetDay - 6L
        val dailySums = sessions
            .filter { it.startTimeMillis <= atTimestamp }
            .groupBy { TrainingDataUtils.toLocalEpochDay(it.startTimeMillis) }
            .mapValues { (_, list) -> list.sumOf { (it.trimpScore ?: 0f).toDouble() }.toFloat() }

        val priorMean = (startDay until targetDay)
            .map { d -> dailySums[d] ?: 0f }
            .average()
            .toFloat()
        val todayLoad = dailySums[targetDay] ?: 0f
        if (todayLoad <= 0f) return 0f
        return ((todayLoad - priorMean) / priorMean.coerceAtLeast(10f)).coerceIn(-1f, 5f)
    }

    private fun calculateIndexedSlope(values: List<Float>): Float {
        if (values.size < 2) return 0f
        return calculateLinearSlope(values.mapIndexed { idx, v -> idx.toDouble() to v.toDouble() })
    }

    private fun calculateLinearSlope(points: List<Pair<Double, Double>>): Float {
        if (points.size < 2) return 0f
        val xMean = points.map { it.first }.average()
        val yMean = points.map { it.second }.average()
        var numerator = 0.0
        var denominator = 0.0
        for ((x, y) in points) {
            numerator += (x - xMean) * (y - yMean)
            denominator += (x - xMean).pow(2.0)
        }
        return if (denominator > 1e-9) (numerator / denominator).toFloat() else 0f
    }
}
