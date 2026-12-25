package com.jay.fitnessanalyzer.domain.usecase

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import com.jay.fitnessanalyzer.domain.model.*

data class EnsembleReadinessResult(
    val trimpRefined: Float,
    val vo2Refined: Float,
    val recoveryHours: Float,
    val riskProbability: Float,
    val forecastTrimp: FloatArray,
    val readinessScore: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EnsembleReadinessResult

        if (trimpRefined != other.trimpRefined) return false
        if (vo2Refined != other.vo2Refined) return false
        if (recoveryHours != other.recoveryHours) return false
        if (riskProbability != other.riskProbability) return false
        if (readinessScore != other.readinessScore) return false
        if (!forecastTrimp.contentEquals(other.forecastTrimp)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = trimpRefined.hashCode()
        result = 31 * result + vo2Refined.hashCode()
        result = 31 * result + recoveryHours.hashCode()
        result = 31 * result + riskProbability.hashCode()
        result = 31 * result + readinessScore.hashCode()
        result = 31 * result + forecastTrimp.contentHashCode()
        return result
    }
}

private fun JSONArray.toFloatArray(): FloatArray {
    val out = FloatArray(length())
    for (i in 0 until length()) out[i] = getDouble(i).toFloat()
    return out
}

private fun JSONArray.toStringList(): List<String> {
    val out = ArrayList<String>(length())
    for (i in 0 until length()) out.add(getString(i))
    return out
}

private class FeatureScaler(
    val features: List<String>,
    private val mean: FloatArray,
    private val std: FloatArray
) {
    init {
        require(features.size == mean.size) { "Feature / mean length mismatch." }
        require(features.size == std.size) { "Feature / std length mismatch." }
    }

    fun normalize(raw: FloatArray): FloatArray {
        require(raw.size == features.size) {
            "Input length ${raw.size} does not match expected ${features.size} for ${features.joinToString()}"
        }
        val out = FloatArray(raw.size)
        for (i in raw.indices) {
            val denom = if (abs(std[i]) < 1e-6f) 1e-6f else std[i]
            val value = raw[i].takeIf { it.isFinite() } ?: mean[i]
            // Models are trained on a bounded feature distribution.  Limiting
            // z-scores avoids numerical instability from malformed sensors.
            out[i] = ((value - mean[i]) / denom).coerceIn(-8f, 8f)
        }
        return out
    }

    fun denormalize(normalized: FloatArray): FloatArray {
        require(normalized.size == features.size) {
            "Input length ${normalized.size} does not match expected ${features.size}"
        }
        val out = FloatArray(normalized.size)
        for (i in normalized.indices) {
            out[i] = normalized[i] * std[i] + mean[i]
        }
        return out
    }

    companion object {
        fun fromAsset(
            context: Context,
            fileName: String,
            expectedFeatures: List<String>,
            nestedKey: String? = null
        ): FeatureScaler {
            val jsonText = context.assets.open(fileName).bufferedReader().use { it.readText() }
            val rootJson = JSONObject(jsonText)

            val json = when {
                nestedKey != null && rootJson.has(nestedKey) -> rootJson.getJSONObject(nestedKey)
                rootJson.has("mean") -> rootJson
                rootJson.has("input_scaler") -> rootJson.getJSONObject("input_scaler")
                else -> rootJson
            }

            val features = json.optJSONArray("features")?.toStringList() ?: expectedFeatures
            require(features == expectedFeatures) {
                "Scaler feature order mismatch for $fileName.\nExpected: $expectedFeatures\nFound: $features"
            }

            val mean = json.getJSONArray("mean").toFloatArray()
            val std = json.getJSONArray("std").toFloatArray()
            return FeatureScaler(features, mean, std)
        }
    }
}

@Deprecated("Legacy M1-M6 runner retained for comparison only; not used by the production runtime.")
class EnsembleInferenceEngine(private val context: Context) : AutoCloseable {

    private companion object {
        const val TAG = "EnsembleML"

        const val TRIMP_MODEL = "trimp_neural_refiner.tflite"
        const val VO2_MODEL = "vo2max_ensemble_refiner.tflite"
        const val RECOVERY_MODEL = "recovery_regressor.tflite"
        const val RISK_MODEL = "temporal_risk_engine.tflite"
        const val FORECAST_MODEL = "adaptive_load_forecaster.tflite"
        const val GLOBAL_MODEL = "global_correction_layer.tflite"

        const val TRIMP_SCALER = "trimp_neural_refiner.scaler.json"
        const val VO2_SCALER = "vo2max_ensemble_refiner.scaler.json"
        const val RECOVERY_SCALER = "recovery_regressor.scaler.json"
        const val FORECAST_SCALER = "adaptive_load_forecaster.scaler.json"
        const val GLOBAL_SCALER = "global_correction_layer.scaler.json"

        const val RISK_WINDOW = 21
        const val FORECAST_WINDOW = 21
    }

    private var m1: Interpreter? = null
    private var m2: Interpreter? = null
    private var m3: Interpreter? = null
    private var m4: Interpreter? = null
    private var m5: Interpreter? = null
    private var m6: Interpreter? = null

    private var s1: FeatureScaler? = null
    private var s2: FeatureScaler? = null
    private var s3: FeatureScaler? = null
    private var s5: FeatureScaler? = null
    private var s5Target: FeatureScaler? = null
    private var s6: FeatureScaler? = null

    init {
        initializeInterpreters(useHardwareAcceleration = true)
    }

    private fun initializeInterpreters(useHardwareAcceleration: Boolean) {
        close()

        try {
            val options = Interpreter.Options().apply {
                if (useHardwareAcceleration) {
                    setUseNNAPI(true)
                } else {
                    setNumThreads(2)
                }
            }

            s1 = loadScalerOrNull(TRIMP_SCALER, listOf(
                "raw_trimp", "hrv_delta", "thermal_stress", "cardiac_drift", "intensity_ratio", "sleep_debt"
            ))
            s2 = loadScalerOrNull(VO2_SCALER, listOf(
                "speed_to_hr_ratio", "mechanical_efficiency", "grade_factor", "cadence_consistency",
                "duration", "age", "weight", "gender"
            ))
            s3 = loadScalerOrNull(RECOVERY_SCALER, listOf(
                "cumulative_trimp", "sleep_duration", "deep_sleep_pct", "rem_sleep_pct",
                "morning_hrv", "resting_hr_delta", "tsb"
            ))
            s5 = loadScalerOrNull(FORECAST_SCALER, listOf(
                "chronotype_sin", "chronotype_cos", "historical_frequency",
                "typical_intensity", "rest_day_proximity", "chronic_load"
            ), nestedKey = "input_scaler")
            s5Target = loadScalerOrNull(FORECAST_SCALER, listOf(
                "forecast_trimp_1", "forecast_trimp_2", "forecast_trimp_3"
            ), nestedKey = "target_scaler")
            s6 = loadScalerOrNull(GLOBAL_SCALER, listOf(
                "risk_probability", "predicted_recovery", "algorithmic_readiness",
                "consistency_streak", "confidence_score",
                "trimp_refined", "vo2_refined", "forecast_trimp_1", "forecast_trimp_2", "forecast_trimp_3",
                "age", "weight", "gender", "height", "training_age", "fitness", "recovery_speed",
                "heat_tolerance", "injury_proneness", "rest_hr", "max_hr", "baseline_rmssd", "baseline_vo2",
                "chronotype"
            ))

            m1 = loadModel(TRIMP_MODEL, options)
            m2 = loadModel(VO2_MODEL, options)
            m3 = loadModel(RECOVERY_MODEL, options)
            m4 = loadModel(RISK_MODEL, options)
            m5 = loadModel(FORECAST_MODEL, options)
            m6 = loadModel(GLOBAL_MODEL, options)

            Log.d(TAG, "All 6 models loaded. Hardware acceleration: $useHardwareAcceleration")
        } catch (e: Exception) {
            if (useHardwareAcceleration) {
                Log.w(TAG, "Hardware acceleration failed. Falling back to CPU. ${e.message}")
                initializeInterpreters(useHardwareAcceleration = false)
            } else {
                Log.e(TAG, "CRITICAL: Model loading failed on all layers: ${e.message}", e)
            }
        }
    }

    private fun loadModel(fileName: String, options: Interpreter.Options): Interpreter {
        val modelBuffer = context.assets.openFd(fileName).use { afd ->
            FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength
                )
            }
        }
        return Interpreter(modelBuffer, options)
    }

    private fun loadScalerOrNull(
        fileName: String,
        expectedFeatures: List<String>,
        nestedKey: String? = null
    ): FeatureScaler? {
        return try {
            FeatureScaler.fromAsset(context, fileName, expectedFeatures, nestedKey)
        } catch (e: Exception) {
            Log.w(TAG, "Scaler $fileName (key=$nestedKey) not loaded: ${e.message}")
            null
        }
    }

    private inline fun <T> executeWithRecovery(block: () -> T): T {
        return try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Primary inference failed: ${e.message}. Reinitializing on CPU and retrying.")
            initializeInterpreters(useHardwareAcceleration = false)
            try {
                block()
            } catch (e2: Exception) {
                Log.e(TAG, "CRITICAL: Inference failed on CPU fallback: ${e2.message}", e2)
                throw e2
            }
        }
    }

    private fun packSequence(
        rows: List<FloatArray>,
        expectedRows: Int,
        expectedCols: Int
    ): ByteBuffer {
        val padded = when {
            rows.size < expectedRows -> List(expectedRows - rows.size) { FloatArray(expectedCols) } + rows
            rows.size > expectedRows -> rows.takeLast(expectedRows)
            else -> rows
        }

        val buffer = ByteBuffer
            .allocateDirect(expectedRows * expectedCols * 4)
            .order(ByteOrder.nativeOrder())

        for (row in padded) {
            require(row.size == expectedCols) { "Sequence row has ${row.size} cols; expected $expectedCols." }
            for (v in row) buffer.putFloat(v)
        }

        buffer.rewind()
        return buffer
    }

    fun buildRiskEngineFeatures(
        load: LoadMetrics,
        fitness: FitnessMetrics,
        efficiencyDecay: Float,
        autonomicInstability: Float,
        loadJump: Float
    ): M4_RiskDay {
        // NOTE: M4 requires rolling Z-score normalization (28-day window).
        // This helper returns raw features; use normalizeRiskDay() before running inference.
        return M4_RiskDay(
            acwr = load.acwr,
            monotony = load.monotony,
            strain = load.strain,
            ctlSlope = fitness.ctlSlope,
            efficiencyDecay = efficiencyDecay,
            autonomicInstability = autonomicInstability,
            loadJump = loadJump
        )
    }

    /**
     * Performs rolling Z-score normalization for M4 features.
     */
    fun normalizeRiskDay(
        raw: M4_RiskDay,
        mean: M4_RiskDay,
        std: M4_RiskDay
    ): M4_RiskDay = PredictionMath.normalizeRiskDay(raw, mean, std)

    /**
     * Normalizes an ordered risk history without using a day's own value to
     * establish its baseline.  This is important for both live inference and
     * simulations: including the current day leaks the event being scored into
     * its own reference distribution.
     */
    fun normalizeRiskSequence(rawSequence: List<M4_RiskDay>): List<M4_RiskDay> =
        PredictionMath.normalizeRiskSequence(rawSequence)

    /**
     * Model 1: TRIMP Neural Refiner
     * Exact input order:
     * raw_trimp, hrv_delta, thermal_stress, cardiac_drift, intensity_ratio, sleep_debt
     */
    fun runM1(input: M1_TrimpInput): Float = executeWithRecovery {
        val out = Array(1) { FloatArray(1) }
        val inp = s1?.normalize(input.toFloatArray()) ?: input.toFloatArray()
        requireNotNull(m1) { "TRIMP model is unavailable" }.run(inp, out)
        out[0][0].also { require(it.isFinite()) { "TRIMP model returned a non-finite value" } }
    }

    /**
     * Model 2: VO2Max Ensemble Refiner
     * Exact input order:
     * speed_to_hr_ratio, mechanical_efficiency, grade_factor, cadence_consistency,
     * duration, age, weight, gender
     */
    fun runM2(input: M2_Vo2Input): Float = executeWithRecovery {
        val out = Array(1) { FloatArray(1) }
        val inp = s2?.normalize(input.toFloatArray()) ?: input.toFloatArray()
        requireNotNull(m2) { "VO2 model is unavailable" }.run(inp, out)
        out[0][0].also { require(it.isFinite()) { "VO2 model returned a non-finite value" } }
    }

    /**
     * Model 3: Recovery Regressor
     * Exact input order:
     * cumulative_trimp, sleep_duration, deep_sleep_pct, rem_sleep_pct,
     * morning_hrv, resting_hr_delta, tsb
     */
    fun runM3(input: M3_RecoveryInput): Float = executeWithRecovery {
        val out = Array(1) { FloatArray(1) }
        val inp = s3?.normalize(input.toFloatArray()) ?: input.toFloatArray()
        requireNotNull(m3) { "Recovery model is unavailable" }.run(inp, out)
        out[0][0].also { require(it.isFinite()) { "Recovery model returned a non-finite value" } }
    }

    /**
     * Model 4: Temporal Risk Engine
     * Expected input shape = (21, 7)
     * Exact input order per timestep:
     * acwr, monotony, strain, ctl_slope, efficiency_decay, autonomic_instability, load_jump
     *
     * Pass the 21-row pre-normalized sequence here.
     */
    fun runM4(sequence: List<M4_RiskDay>): Float = executeWithRecovery {
        val out = Array(1) { FloatArray(1) }
        val buffer = packSequence(
            sequence.map { it.toFloatArray() },
            expectedRows = RISK_WINDOW,
            expectedCols = 7
        )
        m4?.run(buffer, out)
        out[0][0]
    }

    /**
     * Model 5: Adaptive Load Forecaster
     * Expected input shape = (21, 6)
     * Exact input order per timestep:
     * chronotype_sin, chronotype_cos, historical_frequency,
     * typical_intensity, rest_day_proximity, chronic_load
     *
     * Returns 3 outputs: predicted TRIMP for the next 3 workouts.
     */
    fun runM5(sequence: List<M5_ForecastDay>): FloatArray = executeWithRecovery {
        val out = Array(1) { FloatArray(3) }

        val rows = sequence.map { s ->
            val raw = s.toFloatArray()
            s5?.normalize(raw) ?: raw
        }

        val buffer = packSequence(
            rows = rows,
            expectedRows = FORECAST_WINDOW,
            expectedCols = 6
        )

        m5?.run(buffer, out)
        val prediction = out[0]
        return s5Target?.denormalize(prediction) ?: prediction
    }

    /**
     * Model 6: Global Correction Layer
     * Exact input order:
     * risk_probability, predicted_recovery, algorithmic_readiness, consistency_streak, confidence_score,
     * trimp_refined, vo2_refined, forecast_trimp_1, forecast_trimp_2, forecast_trimp_3,
     * age, weight, gender, height, training_age, fitness, recovery_speed, heat_tolerance,
     * injury_proneness, rest_hr, max_hr, baseline_rmssd, baseline_vo2, chronotype
     */
    fun runM6(input: M6_GlobalInput): Float = executeWithRecovery {
        val out = Array(1) { FloatArray(1) }
        val raw = input.toFloatArray()
        val inp = s6?.normalize(raw) ?: raw
        m6?.run(inp, out)
        out[0][0]
    }

    /**
     * Partial chain for individual session enrichment (M1 -> M2 -> M3).
     * Ensures refined TRIMP is passed into the recovery predictor.
     */
    fun runSessionInference(
        trimpInput: M1_TrimpInput,
        vo2Input: M2_Vo2Input?,
        recoveryInput: M3_RecoveryInput
    ): Triple<Float, Float, Float> {
        val trimp = runM1(trimpInput).coerceAtLeast(0f)
        val vo2 = vo2Input?.let { runM2(it) } ?: 0f
        // Preserve 24h cumulative TRIMP when it already includes prior same-day/24h load
        val cumulative24h = maxOf(recoveryInput.cumulativeTrimp, trimp)
        val recovery = runM3(recoveryInput.copy(cumulativeTrimp = cumulative24h))
        return Triple(trimp, vo2, recovery)
    }

    /**
     * Sequential chain for the full six-model pipeline.
     * M6 is automatically filled with M1/M2/M3/M4/M5 outputs and derived readiness.
     */
    fun runSequentialInference(
        trimpInput: M1_TrimpInput,
        vo2Input: M2_Vo2Input,
        recoveryInput: M3_RecoveryInput,
        riskSequence: List<M4_RiskDay>,
        forecastSequence: List<M5_ForecastDay>,
        baseGlobalInput: M6_GlobalInput
    ): EnsembleReadinessResult {
        val trimp = runM1(trimpInput).coerceAtLeast(0f)
        val vo2 = runM2(vo2Input)
        // Preserve 24h cumulative load when greater than the single-session refined TRIMP
        val cumulative24h = maxOf(recoveryInput.cumulativeTrimp, trimp)
        val recovery = runM3(recoveryInput.copy(cumulativeTrimp = cumulative24h))
        val risk = runM4(riskSequence)
        val forecast = runM5(forecastSequence)

        val algorithmicReadiness = if (baseGlobalInput.algorithmicReadiness > 0f) {
            baseGlobalInput.algorithmicReadiness
        } else {
            val sleepQuality = (recoveryInput.sleepDurationHours * (recoveryInput.deepSleepPct + recoveryInput.remSleepPct + 0.5f)).coerceIn(0f, 10f)
            (100f - 0.72f * trimpInput.rawTrimp - 0.55f * recovery + 8.0f * sleepQuality).coerceIn(0f, 100f)
        }

        val globalInput = baseGlobalInput.copy(
            riskProbability = risk,
            predictedRecovery = recovery,
            algorithmicReadiness = algorithmicReadiness,
            trimpRefined = trimp,
            vo2Refined = vo2,
            forecastTrimp1 = forecast.getOrElse(0) { 0f },
            forecastTrimp2 = forecast.getOrElse(1) { 0f },
            forecastTrimp3 = forecast.getOrElse(2) { 0f }
        )

        val readiness = runM6(globalInput)

        return EnsembleReadinessResult(
            trimpRefined = trimp,
            vo2Refined = vo2,
            recoveryHours = recovery,
            riskProbability = risk,
            forecastTrimp = forecast,
            readinessScore = readiness
        )
    }

    override fun close() {
        m1?.close(); m1 = null
        m2?.close(); m2 = null
        m3?.close(); m3 = null
        m4?.close(); m4 = null
        m5?.close(); m5 = null
        m6?.close(); m6 = null
    }
}
