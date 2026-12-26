package com.jay.fitnessanctuary.data.repository

import com.jay.fitnessanctuary.domain.model.HeartRateSample

data class RawHeartRateSeries(
    val sourcePackage: String?,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val samples: List<HeartRateSample>,
    val isSessionWide: Boolean = false
)

/**
 * Deduplicates overlapping Health Connect HeartRateRecord streams for workouts,
 * preferring the workout's origin package, high-frequency workout tracking (e.g., 1 Hz
 * over 1-min background blocks), and session-wide records covering the exercise timestamp
 * (using the same >=70% workout duration overlap threshold as Distance & Active Calories)
 * while still filling genuine gaps.
 *
 * Intentionally NOT used for non-workout daily HR data, which remains 1-min sampled.
 */
object WorkoutHeartRateProcessor {

    private data class RankedSeries(
        val priorityIndex: Int,
        val matchesPreferred: Boolean,
        val isHighFrequency: Boolean,
        val isSessionWide: Boolean,
        val densityHz: Double,
        val sampleCount: Int,
        val samples: List<HeartRateSample>
    )

    fun mergeWorkoutHeartRateSamples(
        seriesList: List<RawHeartRateSeries>,
        workoutStartMillis: Long,
        workoutEndMillis: Long,
        preferredPackage: String? = null,
        gapThresholdMillis: Long = 15_000L
    ): List<HeartRateSample> {
        if (seriesList.isEmpty()) return emptyList()

        val ranked = seriesList.mapNotNull { series ->
            val inWindow = series.samples
                .filter { it.timestampMillis in workoutStartMillis..workoutEndMillis && it.bpm in 30..240 }
                .sortedBy { it.timestampMillis }
            if (inWindow.isEmpty()) return@mapNotNull null

            val effectiveStart = maxOf(series.startTimeMillis, workoutStartMillis)
            val effectiveEnd = minOf(series.endTimeMillis, workoutEndMillis)
            val durationSec = ((effectiveEnd - effectiveStart) / 1000L).coerceAtLeast(1L)
            val densityHz = inWindow.size.toDouble() / durationSec.toDouble()
            val matchesPreferred = preferredPackage != null && series.sourcePackage == preferredPackage
            val isHighFreq = densityHz >= 0.05
            val isSessionWide = series.isSessionWide

            RankedSeries(
                priorityIndex = 0,
                matchesPreferred = matchesPreferred,
                isHighFrequency = isHighFreq,
                isSessionWide = isSessionWide,
                densityHz = densityHz,
                sampleCount = inWindow.size,
                samples = inWindow
            )
        }.sortedWith(
            compareByDescending<RankedSeries> { it.matchesPreferred }
                .thenByDescending { it.isSessionWide }
                .thenByDescending { it.isHighFrequency }
                .thenByDescending { it.densityHz }
                .thenByDescending { it.sampleCount }
        ).mapIndexed { idx, item ->
            item.copy(priorityIndex = idx)
        }

        if (ranked.isEmpty()) return emptyList()

        // Calculate effective gap tolerance based on the primary accepted stream's sampling interval.
        val primaryDensityHz = ranked.first().densityHz
        val dynamicGapThresholdMs = if (primaryDensityHz > 0) {
            (1000.0 / primaryDensityHz * 1.5).toLong().coerceIn(gapThresholdMillis, 300_000L)
        } else {
            gapThresholdMillis
        }

        // Track accepted samples along with their source priority rank for same-second dedup.
        val accepted = ArrayList<Pair<Int, HeartRateSample>>(ranked.first().samples.size)
        var coveredTimestamps = LongArray(0)

        for ((priorityIndex, _, _, _, _, _, samples) in ranked) {
            if (coveredTimestamps.isEmpty()) {
                for (sample in samples) {
                    accepted.add(priorityIndex to sample)
                }
            } else {
                for (sample in samples) {
                    if (!hasSampleNear(coveredTimestamps, sample.timestampMillis, dynamicGapThresholdMs)) {
                        accepted.add(priorityIndex to sample)
                    }
                }
            }
            coveredTimestamps = accepted
                .map { it.second.timestampMillis }
                .sorted()
                .toLongArray()
        }

        // Collapse same-second duplicates, keeping the sample from the highest-priority stream.
        val bestBySecond = LinkedHashMap<Long, Pair<Int, HeartRateSample>>(accepted.size)
        for (entry in accepted.sortedBy { it.second.timestampMillis }) {
            val sec = entry.second.timestampMillis / 1000L
            val existing = bestBySecond[sec]
            if (existing == null || entry.first < existing.first) {
                bestBySecond[sec] = entry
            }
        }

        return bestBySecond.values
            .map { it.second }
            .sortedBy { it.timestampMillis }
    }

    fun calculateTimeWeightedAverageHr(samples: List<HeartRateSample>): Double? {
        if (samples.isEmpty()) return null
        if (samples.size == 1) return samples[0].bpm.toDouble()

        val sorted = samples.sortedBy { it.timestampMillis }
        var weightedSum = 0.0
        var totalDtSec = 0.0

        sorted.zipWithNext { cur, next ->
            val dtSec = ((next.timestampMillis - cur.timestampMillis) / 1000.0).coerceIn(0.0, 60.0)
            if (dtSec > 0.0) {
                weightedSum += ((cur.bpm + next.bpm) / 2.0) * dtSec
                totalDtSec += dtSec
            }
        }

        return if (totalDtSec > 0.0) {
            weightedSum / totalDtSec
        } else {
            sorted.map { it.bpm }.average()
        }
    }

    fun coveredDurationSeconds(samples: List<HeartRateSample>): Double {
        if (samples.size < 2) return 0.0
        val sorted = samples.sortedBy { it.timestampMillis }
        var totalDtSec = 0.0
        sorted.zipWithNext { cur, next ->
            totalDtSec += ((next.timestampMillis - cur.timestampMillis) / 1000.0).coerceIn(0.0, 60.0)
        }
        return totalDtSec
    }

    private fun hasSampleNear(sortedTimestamps: LongArray, target: Long, toleranceMs: Long): Boolean {
        if (sortedTimestamps.isEmpty()) return false
        val idx = sortedTimestamps.binarySearch(target)
        if (idx >= 0) return true
        val insertionPoint = -idx - 1
        if (insertionPoint > 0 && target - sortedTimestamps[insertionPoint - 1] <= toleranceMs) {
            return true
        }
        if (insertionPoint < sortedTimestamps.size && sortedTimestamps[insertionPoint] - target <= toleranceMs) {
            return true
        }
        return false
    }
}
