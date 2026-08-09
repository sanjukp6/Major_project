package com.majorpresage.stressassessment

import android.os.Handler
import android.os.Looper

/**
 * Orchestrates the calibration -> live-prediction lifecycle on a 30s stride (matching
 * Phase 1's windowing.py stride_sec=30.0 -- our window here is really "whatever
 * Presage/MediaPipe samples arrived since the last tick" rather than a true rolling 60s
 * window, an already-accepted approximation of the Python training pipeline's windowing).
 *
 * Milestone 3 complete: behavioral features (blink_rate_per_min, ear_mean, ear_std,
 * ear_min) now come from real per-frame EAR values accumulated in [faceEarAccumulator]
 * (fed by MainActivity from Presage's Face.landmarksList -- see FaceEarExtractor and
 * MainActivity's bindSdk() for how the landmark schema was confirmed, not guessed).
 */
class StressPipelineController(
    private val cardioAccumulator: PresageCardioAccumulator,
    private val faceEarAccumulator: FaceEarExtractor.BehavioralWindowAccumulator,
    private val calibrationSession: CalibrationSession,
    private val stressClassifier: StressClassifier,
    private val strideMs: Long = 30_000L,
    private val calibrationDurationMs: Long = 60_000L,
    private val onCalibrationProgress: (elapsedMs: Long, totalMs: Long) -> Unit = { _, _ -> },
    private val onCalibrationComplete: () -> Unit = {},
    private val onPrediction: (StressClassifier.Prediction) -> Unit = {},
    private val onWindowSkipped: (reason: String) -> Unit = {},
) {
    private companion object {
        // Presage's face-driven metrics (landmarks) are "frame-driven... rate-limited to
        // about 30 Hz" per the SDK's own docs (android/docs/metrics.md) -- not a guaranteed
        // exact rate, just their documented upper bound. Used only to convert
        // FaceEarExtractor.MIN_CONSEC_SEC into a frame count; if on-device testing shows
        // blink counts look off, measure real inter-sample timestamps instead of assuming
        // this constant.
        const val FACE_SAMPLE_FPS_HZ = 30f
    }

    private enum class State { IDLE, CALIBRATING, LIVE }

    private val handler = Handler(Looper.getMainLooper())
    private var state = State.IDLE
    private var calibrationStartMs = 0L

    private val tick = object : Runnable {
        override fun run() {
            when (state) {
                State.CALIBRATING -> {
                    val elapsed = System.currentTimeMillis() - calibrationStartMs
                    onCalibrationProgress(elapsed, calibrationDurationMs)
                    addCurrentWindowAsCalibrationSample()
                    if (elapsed >= calibrationDurationMs) {
                        finishCalibration()
                    }
                }
                State.LIVE -> {
                    runLiveWindow()
                }
                State.IDLE -> Unit
            }
            if (state != State.IDLE) handler.postDelayed(this, strideMs)
        }
    }

    fun startCalibration() {
        calibrationSession.reset()
        cardioAccumulator.reset()
        faceEarAccumulator.reset()
        calibrationStartMs = System.currentTimeMillis()
        state = State.CALIBRATING
        handler.postDelayed(tick, strideMs)
    }

    fun stop() {
        state = State.IDLE
        handler.removeCallbacks(tick)
    }

    private fun rawFeaturesOrNull(): FloatArray? {
        val cardio = cardioAccumulator.computeWindowFeatures() ?: return null
        val behavioral = faceEarAccumulator.computeFeatures(FACE_SAMPLE_FPS_HZ, strideMs / 1000f)
        // No face frames at all this window -> ear_mean/std/min would be NaN, which would
        // silently poison the TFLite prediction rather than crash. Treat exactly like "no
        // cardio signal": skip the window instead of feeding NaN forward.
        if (behavioral.fracFramesFaceDetected <= 0f) return null
        return floatArrayOf(
            behavioral.blinkRatePerMin, behavioral.earMean, behavioral.earStd, behavioral.earMin,
            cardio.meanHrBpm, cardio.sdnnMs, cardio.rmssdMs,
        )
    }

    private fun addCurrentWindowAsCalibrationSample() {
        val features = rawFeaturesOrNull()
        cardioAccumulator.startNewWindow()
        faceEarAccumulator.reset()
        if (features == null) {
            onWindowSkipped("No cardio/face signal yet during calibration -- keep face in frame")
            return
        }
        calibrationSession.addSample(features)
    }

    private fun finishCalibration() {
        if (calibrationSession.sampleCount == 0) {
            // No usable samples across the whole calibration period -- stay in
            // CALIBRATING rather than lock in a bogus all-zero baseline.
            onWindowSkipped("Calibration found no usable signal -- retrying")
            calibrationStartMs = System.currentTimeMillis()
            return
        }
        calibrationSession.finishCalibration()
        state = State.LIVE
        onCalibrationComplete()
    }

    private fun runLiveWindow() {
        val raw = rawFeaturesOrNull()
        cardioAccumulator.startNewWindow()
        faceEarAccumulator.reset()
        if (raw == null) {
            onWindowSkipped("No cardio/face signal this window -- keep face in frame")
            return
        }
        val relative = calibrationSession.toRelative(raw)
        val prediction = stressClassifier.predict(relative)
        onPrediction(prediction)
    }
}
