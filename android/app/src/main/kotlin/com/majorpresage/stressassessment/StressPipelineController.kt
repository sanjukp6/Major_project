package com.majorpresage.stressassessment

import android.os.Handler
import android.os.Looper

/**
 * Orchestrates the calibration -> live-prediction lifecycle on a 30s stride (matching
 * Phase 1's windowing.py: window_sec=60.0, stride_sec=30.0 -- our window here is really
 * "whatever Presage/MediaPipe samples arrived since the last tick", which approximates
 * that stride once real EAR extraction is added in Milestone 3).
 *
 * IMPORTANT, temporary: behavioral features (blink_rate_per_min, ear_mean, ear_std,
 * ear_min) are hardcoded to 0f (their baseline-relative "no change" value) until
 * Milestone 3 wires in FaceEarExtractor for real. This lets the Presage/cardio half of the
 * pipeline be tested end-to-end now without waiting on the MediaPipe integration --
 * predictions from this state are NOT meaningful yet, only useful for confirming the
 * cardio data flow and calibration timing work correctly.
 */
class StressPipelineController(
    private val cardioAccumulator: PresageCardioAccumulator,
    private val calibrationSession: CalibrationSession,
    private val stressClassifier: StressClassifier,
    private val strideMs: Long = 30_000L,
    private val calibrationDurationMs: Long = 60_000L,
    private val onCalibrationProgress: (elapsedMs: Long, totalMs: Long) -> Unit = { _, _ -> },
    private val onCalibrationComplete: () -> Unit = {},
    private val onPrediction: (StressClassifier.Prediction) -> Unit = {},
    private val onWindowSkipped: (reason: String) -> Unit = {},
) {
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
        // blink_rate_per_min, ear_mean, ear_std, ear_min hardcoded until Milestone 3 --
        // see class doc.
        return floatArrayOf(0f, 0f, 0f, 0f, cardio.meanHrBpm, cardio.sdnnMs, cardio.rmssdMs)
    }

    private fun addCurrentWindowAsCalibrationSample() {
        val features = rawFeaturesOrNull()
        cardioAccumulator.startNewWindow()
        if (features == null) {
            onWindowSkipped("No cardio signal yet during calibration -- keep face in frame")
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
        if (raw == null) {
            onWindowSkipped("No cardio signal this window -- keep face in frame")
            return
        }
        val relative = calibrationSession.toRelative(raw)
        val prediction = stressClassifier.predict(relative)
        onPrediction(prediction)
    }
}
