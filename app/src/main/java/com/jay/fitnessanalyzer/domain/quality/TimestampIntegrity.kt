package com.jay.fitnessanalyzer.domain.quality

data class TimestampIntegrityResult(val ordered: Boolean, val duplicateCount: Int, val invalidIntervalCount: Int)

object TimestampIntegrity {
    fun assess(timestamps: List<Long>): TimestampIntegrityResult {
        var invalid = 0
        timestamps.zipWithNext().forEach { (a, b) -> if (b <= a) invalid++ }
        return TimestampIntegrityResult(timestamps.zipWithNext().all { (a, b) -> b >= a }, timestamps.size - timestamps.distinct().size, invalid)
    }
}
