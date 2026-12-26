package com.jay.fitnessanctuary.domain.ml.uncertainty

/** Split conformal absolute-residual radius. Calibration data must be held out from model fitting. */
class PredictionIntervalCalibrator private constructor(
    private val radius: Double,
    val nominalCoverage: Double,
    val calibrationCount: Int,
) {
    fun interval(prediction: Double): Pair<Double, Double> {
        require(prediction.isFinite())
        return (prediction - radius) to (prediction + radius)
    }

    companion object {
        fun fit(absoluteResiduals: List<Double>, nominalCoverage: Double): PredictionIntervalCalibrator {
            require(nominalCoverage in 0.5..0.999)
            val residuals = absoluteResiduals.filter { it.isFinite() && it >= 0.0 }.sorted()
            require(residuals.size >= 20) { "At least 20 independent calibration residuals are required" }
            val rank = kotlin.math.ceil((residuals.size + 1) * nominalCoverage).toInt().coerceAtMost(residuals.size) - 1
            return PredictionIntervalCalibrator(residuals[rank], nominalCoverage, residuals.size)
        }
    }
}
