package com.jay.fitnessanalyzer.domain.ml

import com.jay.fitnessanalyzer.domain.model.metric.MetricEstimate

data class Vo2CalibrationFeatures(val protocolId: String, val modality: String, val features: Map<String, Double?>)
data class RecoveryForecastFeatures(val targetDefinition: String, val horizonHours: Int, val features: Map<String, Double?>)
data class EpocFeatures(val modality: String, val features: Map<String, Double?>)

interface Vo2ResidualModel { fun refine(input: Vo2CalibrationFeatures): MetricEstimate<Double> }
interface RecoveryTrajectoryModel { fun forecast(input: RecoveryForecastFeatures): MetricEstimate<Double> }
interface EpocModel { fun estimate(input: EpocFeatures): MetricEstimate<Double> }

/** No learned model is enabled until it declares an independent target and validation record. */
data class FitnessModelDescriptor(
    val modelId: String,
    val version: String,
    val inputSchemaVersion: String,
    val outputSchemaVersion: String,
    val sha256: String,
    val targetDefinition: String,
    val referenceStandard: String,
    val enabled: Boolean,
)
