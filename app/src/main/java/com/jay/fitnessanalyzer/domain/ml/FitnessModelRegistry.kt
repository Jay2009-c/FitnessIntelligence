package com.jay.fitnessanalyzer.domain.ml

/** Registry defaults empty. A descriptor must declare its independent target and reference. */
class FitnessModelRegistry(descriptors: List<FitnessModelDescriptor> = emptyList()) {
    private val models = descriptors.associateBy { it.modelId to it.version }

    init { require(models.size == descriptors.size) { "Duplicate model id/version" } }

    fun enabled(modelId: String): List<FitnessModelDescriptor> = models.values
        .filter { it.modelId == modelId && it.enabled && it.targetDefinition.isNotBlank() && it.referenceStandard.isNotBlank() }
        .sortedByDescending { it.version }

    fun all(): List<FitnessModelDescriptor> = models.values.toList()
}
