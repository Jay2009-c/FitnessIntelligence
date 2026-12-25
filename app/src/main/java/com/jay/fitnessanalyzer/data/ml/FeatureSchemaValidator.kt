package com.jay.fitnessanalyzer.data.ml

import com.jay.fitnessanalyzer.domain.ml.ModelFeatureSchema

object FeatureSchemaValidator {
    fun validate(schema: ModelFeatureSchema, actualInputShape: IntArray, actualOutputShape: IntArray) {
        schema.validate()
        require(schema.inputShape == actualInputShape.toList()) { "TFLite input tensor shape does not match feature schema" }
        require(schema.outputShape == actualOutputShape.toList()) { "TFLite output tensor shape does not match feature schema" }
    }

    fun normalize(schema: ModelFeatureSchema, values: Map<String, Double?>): FloatArray {
        schema.validate()
        require(values.keys.containsAll(schema.features.map { it.name })) { "Feature map does not cover the declared schema" }
        return schema.features.map { feature ->
            val value = values[feature.name]
            if (value == null || !value.isFinite()) {
                require(feature.missingAllowed) { "Required feature ${feature.name} is missing" }
                0f
            } else {
                val normalized = if (feature.mean != null && feature.scale != null) (value - feature.mean) / feature.scale else value
                require(normalized.isFinite()) { "Feature ${feature.name} is non-finite after normalization" }
                normalized.toFloat()
            }
        }.toFloatArray()
    }
}
