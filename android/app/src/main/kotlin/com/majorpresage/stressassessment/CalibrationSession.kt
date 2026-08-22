package com.majorpresage.stressassessment

/**
 * Implements the baseline-relative feature transform the model was trained on (see
 * PLAN.md's "Baseline-relative features" section): every feature must be expressed as a
 * delta from the user's own resting-state (T1-equivalent) mean, not an absolute value.
 * This is not optional -- the model was trained exclusively on baseline-relative inputs;
 * feeding it raw absolute values will silently produce wrong predictions, not a crash.
 *
 * Usage: collect raw feature vectors (same 7-feature order as StressClassifier expects)
 * while the user rests for ~30s (see StressPipelineController.calibrationDurationMs), call
 * finishCalibration() once, then run every subsequent live window through toRelative()
 * before StressClassifier.predict().
 */
class CalibrationSession(private val nFeatures: Int = 7) {
    private val samples = mutableListOf<FloatArray>()
    private var baseline: FloatArray? = null

    val isCalibrated: Boolean get() = baseline != null
    val sampleCount: Int get() = samples.size

    fun addSample(rawFeatures: FloatArray) {
        require(rawFeatures.size == nFeatures) {
            "Expected $nFeatures features, got ${rawFeatures.size}"
        }
        samples.add(rawFeatures)
    }

    /** Call once after collecting baseline samples. Averages across every sample added --
     * more samples during calibration (e.g. one per stride window over 60s+) smooth out
     * noise in the resting-state estimate. */
    fun finishCalibration(): FloatArray {
        check(samples.isNotEmpty()) {
            "No samples collected -- call addSample() during the calibration recording first"
        }
        val means = FloatArray(nFeatures) { i -> samples.map { it[i] }.average().toFloat() }
        baseline = means
        return means
    }

    fun toRelative(rawFeatures: FloatArray): FloatArray {
        val b = checkNotNull(baseline) { "Not calibrated yet -- call finishCalibration() first" }
        require(rawFeatures.size == nFeatures) {
            "Expected $nFeatures features, got ${rawFeatures.size}"
        }
        return FloatArray(nFeatures) { i -> rawFeatures[i] - b[i] }
    }

    fun reset() {
        samples.clear()
        baseline = null
    }
}
