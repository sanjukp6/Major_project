package com.majorpresage.stressassessment

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale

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
    // Further shortened from 30_000L to 20_000L (both constants, kept equal so calibration
    // still completes on the first tick) so the first result lands at ~40s total (20s
    // calibration + 20s live) instead of ~60s -- another demo-pacing decision. Must stay
    // equal to each other: if calibrationDurationMs > strideMs, calibration silently waits
    // an extra tick before checking completion. Same noise trade-off as the 30s change
    // applies, just more so -- an even smaller window of blink/pulse samples to average per
    // reading. Revert both to 30_000L (or higher) if predictions look noisier than what
    // that pacing showed.
    private val strideMs: Long = 20_000L,
    private val calibrationDurationMs: Long = 20_000L,
    private val onCalibrationProgress: (elapsedMs: Long, totalMs: Long) -> Unit = { _, _ -> },
    private val onCalibrationComplete: () -> Unit = {},
    private val onPrediction: (StressClassifier.Prediction) -> Unit = {},
    private val onWindowSkipped: (reason: String) -> Unit = {},
    // Called instead of retrying forever once MAX_CALIBRATION_RETRIES consecutive windows
    // all come up with zero usable samples -- e.g. poor lighting or the face never
    // steadying in frame. Caller should stop the session and tell the user to check
    // conditions and try again, not fall back to a fabricated baseline.
    private val onCalibrationFailed: () -> Unit = {},
) {
    private companion object {
        // Presage's face-driven metrics (landmarks) are "frame-driven... rate-limited to
        // about 30 Hz" per the SDK's own docs (android/docs/metrics.md) -- not a guaranteed
        // exact rate, just their documented upper bound. Used only to convert
        // FaceEarExtractor.MIN_CONSEC_SEC into a frame count; if on-device testing shows
        // blink counts look off, measure real inter-sample timestamps instead of assuming
        // this constant.
        const val FACE_SAMPLE_FPS_HZ = 30f

        // Nothing in this app persists output anywhere (no file, no DB) -- this is the
        // only record of what the pipeline actually computed each window. Filter Logcat
        // on this tag to watch values live, e.g. during a manual blink/squint test.
        const val TAG = "StressPipeline"

        // Retrying forever when no signal ever arrives (bad lighting, face never steady)
        // made a stuck session indistinguishable from a working one -- cap it at 2 retries
        // (3 total attempts, ~60s at the current 20s stride) and surface a real failure
        // instead. On-device testing showed most sessions succeed within 0-2 retries; a few
        // outliers took more, but letting those run unbounded is worse than asking the user
        // to retry with better conditions.
        const val MAX_CALIBRATION_RETRIES = 2

        fun formatFeatures(f: FloatArray): String =
            String.format(
                Locale.ROOT,
                "blink=%.2f earMean=%.4f earStd=%.4f earMin=%.4f hr=%.1f sdnn=%.1f rmssd=%.1f",
                f[0], f[1], f[2], f[3], f[4], f[5], f[6],
            )
    }

    private enum class State { IDLE, CALIBRATING, LIVE }

    private val handler = Handler(Looper.getMainLooper())
    private var state = State.IDLE
    private var calibrationStartMs = 0L
    private var calibrationRetryCount = 0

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
        calibrationRetryCount = 0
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
            val reason = "No cardio/face signal yet during calibration -- keep face in frame"
            Log.w(TAG, "calibration window skipped: $reason")
            onWindowSkipped(reason)
            return
        }
        Log.d(TAG, "calibration sample #${calibrationSession.sampleCount + 1}: ${formatFeatures(features)}")
        calibrationSession.addSample(features)
    }

    private fun finishCalibration() {
        if (calibrationSession.sampleCount == 0) {
            calibrationRetryCount++
            if (calibrationRetryCount > MAX_CALIBRATION_RETRIES) {
                val reason = "Calibration failed after $calibrationRetryCount consecutive " +
                    "windows with no usable signal -- giving up"
                Log.w(TAG, reason)
                stop()
                onCalibrationFailed()
                return
            }
            // No usable samples across this calibration window -- stay in CALIBRATING
            // rather than lock in a bogus all-zero baseline, up to MAX_CALIBRATION_RETRIES.
            val reason = "Calibration found no usable signal -- retrying"
            Log.w(TAG, reason)
            onWindowSkipped(reason)
            calibrationStartMs = System.currentTimeMillis()
            return
        }
        val baseline = calibrationSession.finishCalibration()
        Log.i(TAG, "calibration complete (${calibrationSession.sampleCount} samples): baseline=${formatFeatures(baseline)}")
        state = State.LIVE
        onCalibrationComplete()
    }

    private fun runLiveWindow() {
        val raw = rawFeaturesOrNull()
        cardioAccumulator.startNewWindow()
        faceEarAccumulator.reset()
        if (raw == null) {
            val reason = "No cardio/face signal this window -- keep face in frame"
            Log.w(TAG, "live window skipped: $reason")
            onWindowSkipped(reason)
            return
        }
        val relative = calibrationSession.toRelative(raw)
        val prediction = stressClassifier.predict(relative)
        Log.i(
            TAG,
            "raw=[${formatFeatures(raw)}] relative=[${formatFeatures(relative)}] " +
                "-> ${prediction.level} (${(prediction.confidence * 100).toInt()}%) " +
                "probs=${prediction.probabilities.joinToString(",") { String.format(Locale.ROOT, "%.3f", it) }}",
        )
        onPrediction(prediction)
    }
}
