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
    private companion object {
        // Presage's own docs (android/docs/metrics.md) describe cardio.hrvList as
        // "event/analysis-window driven" with no fixed cadence -- deliberately, since HRV
        // needs enough clean heartbeats to be valid, not a timer. On-device StressPipeline
        // logging across an 11-window (~5.5 min) live session showed fresh sdnn/rmssd on
        // almost every 30s stride, with the single observed gap being one skipped window
        // (~60s). 120_000 is 2x that worst observed gap: long enough not to flag the normal
        // occasional skip as stale, short enough to stop an indefinite reuse of a
        // calibration-era value if the face/signal genuinely drops out for minutes.
        const val HRV_STALE_AFTER_MS = 120_000L
    }

    private val pulseRateSamples = mutableListOf<Double>()
    private var latestSdnn: Double? = null
    private var latestRmssd: Double? = null
    private var lastHrvUpdateWallClockMs: Long = 0L

    /** Call from your existing sdk.metrics.observe callback, in the metrics.hasCardio()
     * branch you already have -- alongside (not instead of) your existing UI updates. */
    fun onPulseRateSample(bpm: Double) {
        pulseRateSamples.add(bpm)
    }

    /** Caller (CaptureActivity) only invokes this when hrv.timestamp has actually advanced
     * past the last-seen value -- so every call here really is a fresh Presage sample, and
     * stamping wall-clock time now is a valid freshness marker. */
    fun onHrvSample(sdnn: Double, rmssd: Double) {
        latestSdnn = sdnn
        latestRmssd = rmssd
        lastHrvUpdateWallClockMs = System.currentTimeMillis()
    }

    private val hrvIsFresh: Boolean
        get() = latestSdnn != null && latestRmssd != null &&
            System.currentTimeMillis() - lastHrvUpdateWallClockMs <= HRV_STALE_AFTER_MS

    val hasEnoughDataForWindow: Boolean
        get() = pulseRateSamples.isNotEmpty() && hrvIsFresh

    /** Call at each window boundary (every strideSec, e.g. 30s) using the samples
     * accumulated since the last call. Returns null if nothing usable arrived this window
     * (e.g. face lost, poor signal, or HRV gone stale) -- caller should skip prediction for
     * that window rather than feed zeros or a calibration-era reading forward, either of
     * which would silently look like real data. */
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
     * sample in the next window, better to reuse the last known value than have the window
     * come up empty entirely) -- hrvIsFresh's timestamp check is what stops that reuse from
     * running away unbounded. */
    fun startNewWindow() {
        pulseRateSamples.clear()
    }

    fun reset() {
        pulseRateSamples.clear()
        latestSdnn = null
        latestRmssd = null
        lastHrvUpdateWallClockMs = 0L
    }

    data class CardioFeatures(val meanHrBpm: Float, val sdnnMs: Float, val rmssdMs: Float)
}
