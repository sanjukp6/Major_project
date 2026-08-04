package com.majorpresage.stressassessment

import android.content.Context
import android.content.res.AssetFileDescriptor
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Wraps models/stress_classifier.tflite (models/model_card.json is the source-of-truth
 * contract this class must match exactly -- feature order, count, and label order).
 *
 * Model input: 7 floats, in this exact order (see PLAN.md's "Phase 3" section for why):
 *   [blink_rate_per_min, ear_mean, ear_std, ear_min, mean_hr_bpm, sdnn_ms, rmssd_ms]
 * IMPORTANT: every value must already be baseline-relative (delta from the user's own
 * resting-calibration mean for that feature), not an absolute value -- see
 * CalibrationSession. Feeding raw absolute values will silently produce wrong predictions,
 * not a crash.
 *
 * Model output: 3 floats, softmax probabilities in label order [Relaxed, Moderate, High].
 */
class StressClassifier(context: Context) : AutoCloseable {

    enum class StressLevel { RELAXED, MODERATE, HIGH }

    data class Prediction(val level: StressLevel, val probabilities: FloatArray) {
        val confidence: Float get() = probabilities.max()
    }

    companion object {
        private const val MODEL_ASSET_NAME = "stress_classifier.tflite"
        private const val N_FEATURES = 7
        private const val N_CLASSES = 3
        private val LABEL_ORDER = arrayOf(StressLevel.RELAXED, StressLevel.MODERATE, StressLevel.HIGH)
    }

    private val interpreter: Interpreter = Interpreter(loadModelFile(context))

    private fun loadModelFile(context: Context): MappedByteBuffer {
        val afd: AssetFileDescriptor = context.assets.openFd(MODEL_ASSET_NAME)
        FileInputStream(afd.fileDescriptor).use { input ->
            val channel: FileChannel = input.channel
            return channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
        }
    }

    /**
     * features must be exactly N_FEATURES long, in the order documented above, and already
     * baseline-relative. Throws IllegalArgumentException on a length mismatch rather than
     * silently misaligning inputs.
     */
    fun predict(features: FloatArray): Prediction {
        require(features.size == N_FEATURES) {
            "Expected $N_FEATURES features, got ${features.size} -- check feature order " +
                "against models/model_card.json"
        }
        val input = arrayOf(features)
        val output = Array(1) { FloatArray(N_CLASSES) }
        interpreter.run(input, output)
        val probabilities = output[0]
        val predictedIdx = probabilities.indices.maxBy { probabilities[it] }
        return Prediction(LABEL_ORDER[predictedIdx], probabilities)
    }

    override fun close() {
        interpreter.close()
    }
}
