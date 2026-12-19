package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.WorkoutType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object TrainingDataUtils {

    /**
     * Converts an epoch timestamp into the user's local calendar epoch-day.
     * Avoids splitting late-evening or early-morning sessions across UTC midnight.
     */
    fun toLocalEpochDay(
        timestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate().toEpochDay()

    /**
     * Returns the epoch-millis for the start of a local calendar day.
     */
    fun localDayStartMillis(
        epochDay: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long = LocalDate.ofEpochDay(epochDay).atStartOfDay(zoneId).toInstant().toEpochMilli()

    /**
     * Identifies synthetic zero-load gap-filler rows created solely for continuous EMA decay.
     * Distinct from real Health-Connect-synced rest days ("REST_<dayEpoch>").
     */
    fun isSyntheticRestDay(session: WorkoutSession): Boolean =
        session.sessionId.startsWith("SYNTH_REST_") || session.notes == "Synthetic rest day"

    /**
     * Distinguishes real recorded workouts from synthetic rest-day or sleep-only placeholders.
     */
    fun isActualWorkout(session: WorkoutSession): Boolean =
        session.durationSeconds > 0 && !isSyntheticRestDay(session) && !session.sessionId.startsWith("REST_")

    /**
     * Injects synthetic zero-load sessions for any calendar dates missing between
     * the first session and the target timestamp (defaults to now).
     * This ensures the continuous date constraint for decay-based calculations.
     */
    fun fillTrainingGaps(
        sessions: List<WorkoutSession>,
        untilTimestamp: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<WorkoutSession> {
        if (sessions.isEmpty()) return emptyList()
        val sorted = sessions.sortedBy { it.startTimeMillis }
        val result = mutableListOf<WorkoutSession>()

        val firstDay = toLocalEpochDay(sorted.first().startTimeMillis, zoneId)
        val targetDay = maxOf(
            toLocalEpochDay(untilTimestamp, zoneId),
            toLocalEpochDay(sorted.last().startTimeMillis, zoneId)
        )

        val sessionsByDay = sorted.groupBy { toLocalEpochDay(it.startTimeMillis, zoneId) }

        for (day in firstDay..targetDay) {
            val daySessions = sessionsByDay[day]
            if (daySessions != null) {
                result.addAll(daySessions)
            } else {
                val ts = localDayStartMillis(day, zoneId)
                result.add(createZeroLoadSession(ts))
            }
        }
        return result
    }

    private fun createZeroLoadSession(timestampMillis: Long): WorkoutSession {
        return WorkoutSession(
            sessionId = "SYNTH_REST_$timestampMillis",
            startTimeMillis = timestampMillis,
            endTimeMillis = timestampMillis + 1000,
            durationSeconds = 0,
            workoutType = WorkoutType.OTHER,
            trimpScore = 0f,
            banisterTrimp = 0f,
            edwardsTrimp = 0f,
            luciaTrimp = 0f,
            isHrvEstimated = true,
            notes = "Synthetic rest day",
        )
    }
}
