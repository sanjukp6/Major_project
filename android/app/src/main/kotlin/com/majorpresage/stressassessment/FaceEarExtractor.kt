package com.majorpresage.stressassessment

import kotlin.math.sqrt

/**
 * Faithful Kotlin port of src/stresspipe/behavioral/ear.py + blink_detector.py +
 * features.py -- kept as our own pass (not Presage's blink signal) specifically because
 * ear_mean was the single highest-importance feature of the original 11-feature model
 * (see PLAN.md's "Phase 3" section). Uses the exact same MediaPipe landmark indices and
 * EAR formula as Phase 1's face_mesh.py, so live features stay numerically consistent
 * with what the model was trained on.
 */
object FaceEarExtractor {
    // Order: [outer_corner, top1, top2, inner_corner, bottom1, bottom2] -- must match
    // face_mesh.py's RIGHT_EYE_EAR_IDX / LEFT_EYE_EAR_IDX exactly.
    val RIGHT_EYE_EAR_IDX = intArrayOf(33, 160, 158, 133, 153, 144)
    val LEFT_EYE_EAR_IDX = intArrayOf(362, 385, 387, 263, 373, 380)

    // config.yaml's ear.threshold / ear.min_consec_sec -- calibrated against real s1/T1
    // data in Phase 1, must match training exactly (see config/config.yaml's comment).
    const val EAR_THRESHOLD = 0.09f
    const val MIN_CONSEC_SEC = 0.10f

    data class Point(val x: Float, val y: Float)

    /** pts must be exactly 6 points in the order documented on RIGHT_EYE_EAR_IDX above.
     * EAR = (||top1-bottom2|| + ||top2-bottom1||) / (2 * ||outer-inner||) -- Soukupova &
     * Cech 2016, same formula as behavioral/ear.py's eye_aspect_ratio(). */
    fun eyeAspectRatio(pts: List<Point>): Float {
        require(pts.size == 6) { "Expected 6 eye points, got ${pts.size}" }
        val vertical = dist(pts[1], pts[5]) + dist(pts[2], pts[4])
        val horizontal = dist(pts[0], pts[3])
        return vertical / (2.0f * horizontal)
    }

    private fun dist(a: Point, b: Point): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    /** Call once per detected frame (average of left/right EAR), or null when no face was
     * detected -- null breaks a blink run exactly like NaN does in the Python version. */
    class BehavioralWindowAccumulator {
        private val earValues = mutableListOf<Float?>()

        fun addFrame(earAvg: Float?) {
            earValues.add(earAvg)
        }

        fun reset() = earValues.clear()

        /** windowSec/fps must match the same window the physiological features (Presage
         * cardio metrics) are being computed over, so all 7 features describe the same
         * time span -- matches windowing.py's window_sec=60.0/stride_sec=30.0. */
        fun computeFeatures(fps: Float, windowSec: Float): BehavioralFeatures {
            val minConsecFrames = maxOf(1, Math.round(MIN_CONSEC_SEC * fps))
            val below = earValues.map { it == null || it < EAR_THRESHOLD }

            var blinkCount = 0
            var runStart: Int? = null
            for (i in below.indices) {
                val isBelow = below[i]
                if (isBelow && runStart == null) {
                    runStart = i
                } else if (!isBelow && runStart != null) {
                    if (i - runStart >= minConsecFrames) blinkCount++
                    runStart = null
                }
            }
            if (runStart != null && below.size - runStart >= minConsecFrames) blinkCount++

            val valid = earValues.filterNotNull()
            val earMean = if (valid.isNotEmpty()) valid.average().toFloat() else Float.NaN
            val earStd = if (valid.isNotEmpty()) {
                val mean = valid.average()
                sqrt(valid.sumOf { (it - mean) * (it - mean) } / valid.size).toFloat()
            } else Float.NaN
            val earMin = valid.minOrNull() ?: Float.NaN

            return BehavioralFeatures(
                blinkRatePerMin = blinkCount / windowSec * 60.0f,
                earMean = earMean,
                earStd = earStd,
                earMin = earMin,
                fracFramesFaceDetected = if (earValues.isNotEmpty()) valid.size.toFloat() / earValues.size else 0f,
            )
        }
    }

    data class BehavioralFeatures(
        val blinkRatePerMin: Float,
        val earMean: Float,
        val earStd: Float,
        val earMin: Float,
        val fracFramesFaceDetected: Float,
    )
}
