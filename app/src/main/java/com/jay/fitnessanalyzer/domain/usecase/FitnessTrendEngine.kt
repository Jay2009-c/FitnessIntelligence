package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.DailyFitnessSnapshot
import com.jay.fitnessanalyzer.domain.model.EfficiencyPoint
import com.jay.fitnessanalyzer.domain.model.FitnessMetrics
import com.jay.fitnessanalyzer.domain.model.LoadMetrics
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.WorkoutType
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.max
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

        val sessionsByDay = validSessions.groupBy {
            TrainingDataUtils.toLocalEpochDay(it.startTimeMillis)
        }

        var ctl42 = 0f
        var ctl28 = 0f
        var atl = 0f
        var recoveryDebt = 0f

        val ctl42History = ArrayDeque<Float>(14)
        val ctl28History = ArrayDeque<Float>(8)
        val dailyLoad7d = ArrayDeque<Double>(7)
        val snapshots = ArrayList<DailyFitnessSnapshot>((today - firstDay + 1).toInt().coerceAtLeast(1))

        val baseRecoveryCapacity = 40f

        for (day in firstDay..today) {
            val daySessions = sessionsByDay[day].orEmpty()
            val dailyLoad = daySessions.sumOf { (it.trimpScore ?: 0f).toDouble() }
                .toFloat()
                .coerceIn(0f, 600f)

            ctl42 += (dailyLoad - ctl42) / 42f
            ctl28 += (dailyLoad - ctl28) / 28f
            atl += (dailyLoad - atl) / 7f

            if (ctl42History.size == 14) ctl42History.removeFirst()
            ctl42History.addLast(ctl42)

            // Uncoupled ACWR: compare ATL against 7-day lagged CTL28 once available,
            // with smooth cold-start maturity damping over the first 21 days.
            val laggedCtl28 = if (ctl28History.size >= 7) ctl28History.first() else ctl28
            if (ctl28History.size == 7) ctl28History.removeFirst()
            ctl28History.addLast(ctl28)

            val daysElapsed = (day - firstDay + 1).toFloat()
            val maturity = (daysElapsed / 21f).coerceIn(0f, 1f)
            val acwr = when {
                atl <= 0.1f && laggedCtl28 <= 0.1f -> 0f
                laggedCtl28 <= 1f -> (1f + ((atl / 15f) - 1f) * maturity).coerceIn(0f, 3f)
                else -> (1f + ((atl / laggedCtl28) - 1f) * maturity).coerceIn(0f, 5f)
            }

            if (dailyLoad7d.size == 7) dailyLoad7d.removeFirst()
            dailyLoad7d.addLast(dailyLoad.toDouble())

            val monotony = computeMonotony(dailyLoad7d)
            val strain = dailyLoad7d.sum().toFloat() * monotony

            // Continuous daily exponential recovery debt clearance scaled by current fitness
            val fitnessMultiplier = (ctl42 / 20f).coerceIn(0.5f, 2.5f)
            val recoveryCapacityPerDay = baseRecoveryCapacity * fitnessMultiplier
            recoveryDebt = max(0f, (recoveryDebt * exp(-0.15f)) - recoveryCapacityPerDay + dailyLoad)

            val tsb = ctl42 - atl
            val ctlSlope = calculateIndexedSlope(ctl42History.toList())

            val fitness = FitnessMetrics(
                ctl = ctl42,
                ctl28 = ctl28,
                atl = atl,
                tsb = tsb,
                ctlSlope = ctlSlope
            )
            val load = LoadMetrics(
                acuteLoad = atl,
                chronicLoad = ctl42,
                acwr = acwr,
                monotony = monotony,
                strain = strain,
                recoveryDebt = recoveryDebt
            )
            snapshots.add(
                DailyFitnessSnapshot(
                    epochDay = day,
                    dayStartMillis = TrainingDataUtils.localDayStartMillis(day),
                    dailyTrimp = dailyLoad,
                    fitness = fitness,
                    load = load
                )
            )
        }

        return snapshots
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

        if (highQualitySessions.isEmpty()) return 0f

        val latestSession = highQualitySessions.first()
        val latestVo2 = latestSession.estimatedVo2Max ?: 0f
        val daysSinceLatest = (atTimestamp - latestSession.startTimeMillis)
            .coerceAtLeast(0L)
            .toFloat() / TimeUnit.DAYS.toMillis(1)

        return if (daysSinceLatest > 7f) {
            val weeksOfRest = (daysSinceLatest - 7f) / 7f
            val recentWindowStart = atTimestamp - TimeUnit.DAYS.toMillis(14)
            val recentActivityFactor = sessions.count {
                TrainingDataUtils.isActualWorkout(it) &&
                    it.startTimeMillis in recentWindowStart..atTimestamp
            }
            val baseDecay = 0.985f
            val adjustedDecay = if (recentActivityFactor >= 4) 0.995f else baseDecay

            (latestVo2 * adjustedDecay.toDouble().pow(weeksOfRest.toDouble())).toFloat()
        } else {
            latestVo2
        }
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

    private fun computeMonotony(loads: Collection<Double>): Float {
        if (loads.none { it > 0.0 }) return 0f
        val mean = loads.average()
        val rawStdDev = sqrt(loads.asSequence().map { (it - mean) * (it - mean) }.average())
        val boundedStdDev = max(rawStdDev, max(mean * 0.15, 1.0))
        return (mean / boundedStdDev).toFloat().coerceIn(0f, 5f)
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
