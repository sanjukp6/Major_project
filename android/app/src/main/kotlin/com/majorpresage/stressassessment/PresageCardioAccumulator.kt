package com.majorpresage.stressassessment

/**
 * Accumulates Presage SmartSpectra cardio samples over a rolling window and reduces them
 * to the 3 physiological features our model needs: mean_hr_bpm, sdnn_ms, rmssd_ms.
 *
 * Design choice, documented since it's a real assumption: mean_hr_bpm is averaged across
 * every pulse-rate sample observed during the window (matches how Phase 1's training data
 * computed mean_hr_bpm -- a mean over all detected peaks in a 60s window). sdnn_ms/rmssd_ms
 * use the MOST RECENT Hrv sample instead of averaging multiple Hrv samples together, since
 * each Hrv sample from Presage already represents an aggregate over Presage's own internal
 * analysis period (undocumented exact length) -- averaging several of those together would
 * mix different analysis windows in a way that's harder to reason about than just taking
 * the latest one at window-close time. Revisit if on-device testing shows this doesn't
 * track well against expectations.
 */
class PresageCardioAccumulator {
    private val pulseRateSamples = mutableListOf<Double>()
    private var latestSdnn: Double? = null
    private var latestRmssd: Double? = null

    /** Call from your existing sdk.metrics.observe callback, in the metrics.hasCardio()
     * branch you already have -- alongside (not instead of) your existing UI updates. */
    fun onPulseRateSample(bpm: Double) {
        pulseRateSamples.add(bpm)
    }

    fun onHrvSample(sdnn: Double, rmssd: Double) {
        latestSdnn = sdnn
        latestRmssd = rmssd
    }

    val hasEnoughDataForWindow: Boolean
        get() = pulseRateSamples.isNotEmpty() && latestSdnn != null && latestRmssd != null

    /** Call at each window boundary (every strideSec, e.g. 30s) using the samples
     * accumulated since the last call. Returns null if nothing usable arrived this window
     * (e.g. face lost, poor signal) -- caller should skip prediction for that window
     * rather than feed zeros, which would silently look like "back to baseline." */
    fun computeWindowFeatures(): CardioFeatures? {
        if (!hasEnoughDataForWindow) return null
        return CardioFeatures(
            meanHrBpm = pulseRateSamples.average().toFloat(),
            sdnnMs = latestSdnn!!.toFloat(),
            rmssdMs = latestRmssd!!.toFloat(),
        )
    }

    /** Call after computeWindowFeatures() so the next window starts fresh. Pulse rate
     * resets; HRV intentionally does NOT reset to null (if Presage produces no new Hrv
     * sample in the next window, better to reuse the last known value than have the
     * window come up empty entirely). */
    fun startNewWindow() {
        pulseRateSamples.clear()
    }

    fun reset() {
        pulseRateSamples.clear()
        latestSdnn = null
        latestRmssd = null
    }

    data class CardioFeatures(val meanHrBpm: Float, val sdnnMs: Float, val rmssdMs: Float)
}
