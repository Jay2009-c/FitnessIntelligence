package com.jay.fitnessanalyzer.domain.model.quality

data class QualityAssessment(
    val validSampleCount: Int,
    val totalSampleCount: Int,
    val coveredDurationMillis: Long,
    val coverageRatio: Double?,
    val flags: Set<String> = emptySet(),
)

data class SufficiencyAssessment(
    val sufficient: Boolean,
    val sampleCount: Int,
    val requiredSampleCount: Int,
    val reasonCode: String? = null,
)

data class UncertaintyAssessment(
    val standardError: Double? = null,
    val intervalMethod: String? = null,
    val calibrated: Boolean = false,
)
