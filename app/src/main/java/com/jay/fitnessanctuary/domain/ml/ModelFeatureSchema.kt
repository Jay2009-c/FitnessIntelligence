package com.jay.fitnessanctuary.domain.ml

data class ModelFeature(
    val name: String,
    val unit: String,
    val missingAllowed: Boolean,
    val mean: Double? = null,
    val scale: Double? = null,
)

data class ModelFeatureSchema(
    val schemaVersion: String,
    val features: List<ModelFeature>,
    val inputShape: List<Int>,
    val outputShape: List<Int>,
    val outputUnit: String,
    val missingMaskFeatureNames: Set<String> = emptySet(),
) {
    fun validate() {
        require(schemaVersion.isNotBlank())
        require(features.isNotEmpty() && features.map { it.name }.distinct().size == features.size)
        require(inputShape.isNotEmpty() && inputShape.all { it > 0 })
        require(outputShape.isNotEmpty() && outputShape.all { it > 0 })
        require(inputShape.drop(1).fold(1, Int::times) == features.size) { "Feature count does not match the declared input tensor" }
        require(missingMaskFeatureNames.all { mask -> features.any { it.name == mask } })
        features.forEach { feature ->
            require(feature.unit.isNotBlank())
            require((feature.mean == null) == (feature.scale == null))
            require(feature.scale == null || (feature.scale.isFinite() && feature.scale > 0.0))
        }
    }
}
