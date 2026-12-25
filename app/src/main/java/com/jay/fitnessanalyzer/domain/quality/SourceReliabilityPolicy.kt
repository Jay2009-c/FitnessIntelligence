package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.SensorQuality

object SourceReliabilityPolicy {
    fun weight(quality: SensorQuality): Double = when (quality) {
        SensorQuality.EXCELLENT -> 1.0
        SensorQuality.GOOD -> 0.85
        SensorQuality.ACCEPTABLE -> 0.65
        SensorQuality.POOR -> 0.35
        SensorQuality.UNKNOWN -> 0.5
    }
}
