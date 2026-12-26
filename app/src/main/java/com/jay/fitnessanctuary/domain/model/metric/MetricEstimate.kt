package com.jay.fitnessanctuary.domain.model.metric

import com.jay.fitnessanctuary.domain.model.quality.QualityAssessment
import com.jay.fitnessanctuary.domain.model.quality.SufficiencyAssessment
import com.jay.fitnessanctuary.domain.model.quality.UncertaintyAssessment

enum class EstimateStatus { MEASURED, CALCULATED, ESTIMATED, PREDICTED, INSUFFICIENT_DATA, INVALID_INPUT }
enum class EvidenceLevel { DIRECT_REFERENCE, VALIDATED_FIELD_PROTOCOL, OBSERVED_WEARABLE, PERSONAL_LONGITUDINAL, POPULATION_PRIOR, SYNTHETIC_ONLY }

data class MetricEvidence(val name: String, val level: EvidenceLevel, val detail: String? = null)

data class MetricEstimate<T>(
    val value: T?,
    val lowerBound: T? = null,
    val upperBound: T? = null,
    val unit: String,
    val status: EstimateStatus,
    val methodId: String,
    val methodVersion: String,
    val evidence: List<MetricEvidence>,
    val signalQuality: QualityAssessment,
    val dataSufficiency: SufficiencyAssessment,
    val uncertainty: UncertaintyAssessment,
    val asOfTimestampMillis: Long,
    val inputFingerprint: String,
    val explanationCode: String? = null,
)
