package com.jay.fitnessanalyzer.data.ml

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.Closeable

/** Generic float tensor runner. No legacy model is instantiated by the production runtime. */
class TfliteModelRunner private constructor(
    private val interpreter: Interpreter,
    private val schema: com.jay.fitnessanalyzer.domain.ml.ModelFeatureSchema,
) : Closeable {
    init {
        require(schema.inputShape.size == 2 && schema.inputShape.first() == 1) { "Runner accepts one flat batch of features" }
        require(schema.outputShape.size == 2 && schema.outputShape.first() == 1) { "Runner accepts one flat output tensor" }
        FeatureSchemaValidator.validate(schema, interpreter.getInputTensor(0).shape(), interpreter.getOutputTensor(0).shape())
        require(interpreter.getInputTensor(0).dataType() == org.tensorflow.lite.DataType.FLOAT32)
        require(interpreter.getOutputTensor(0).dataType() == org.tensorflow.lite.DataType.FLOAT32)
    }

    fun run(features: Map<String, Double?>): FloatArray {
        val flat = FeatureSchemaValidator.normalize(schema, features)
        val input = arrayOf(flat)
        val outputSize = schema.outputShape.fold(1, Int::times)
        val output = Array(1) { FloatArray(outputSize) }
        interpreter.run(input, output)
        return output.single().also { values -> require(values.all { it.isFinite() }) { "Model returned a non-finite value" } }
    }

    override fun close() = interpreter.close()

    companion object {
        fun load(context: Context, assetPath: String, expectedSha256: String, schema: com.jay.fitnessanalyzer.domain.ml.ModelFeatureSchema): TfliteModelRunner {
            val asset = ModelAssetLoader.load(context, assetPath, expectedSha256)
            return TfliteModelRunner(Interpreter(asset.buffer), schema)
        }
    }
}
