# Milestone 2: wire Presage SDK into the real pipeline

Goal: replace Milestone 1's dummy all-zero input with real Presage cardio data flowing
through calibration and into live predictions. Behavioral features (blink/EAR) are still
placeholder zeros -- that's Milestone 3 -- so predictions won't be *accurate* yet, but the
cardio half of the pipeline becomes fully real and testable end to end.

## 1. Copy two more files in

- `kotlin/.../PresageCardioAccumulator.kt`
- `kotlin/.../StressPipelineController.kt`

## 2. Replace the Milestone 1 dummy smoke test

Remove the `dummyFeatures`/one-shot `predict()` call you added in Milestone 1's
`onCreate()` -- it's superseded by the real pipeline below.

## 3. Add new properties near your existing `sdk`/`stressClassifier` declarations

```kotlin
private lateinit var calibrationSession: CalibrationSession
private lateinit var cardioAccumulator: PresageCardioAccumulator
private lateinit var pipelineController: StressPipelineController
```

## 4. Initialize them in `onCreate()`, after `stressClassifier = StressClassifier(this)`

```kotlin
calibrationSession = CalibrationSession()
cardioAccumulator = PresageCardioAccumulator()
pipelineController = StressPipelineController(
    cardioAccumulator = cardioAccumulator,
    calibrationSession = calibrationSession,
    stressClassifier = stressClassifier,
    onCalibrationProgress = { elapsed, total ->
        val secondsLeft = ((total - elapsed) / 1000).coerceAtLeast(0)
        stressLevelLabel.text = "Calibrating... ${secondsLeft}s left (stay relaxed)"
    },
    onCalibrationComplete = {
        stressLevelLabel.text = "Calibrated -- predicting..."
    },
    onPrediction = { prediction ->
        val pct = (prediction.confidence * 100).toInt()
        stressLevelLabel.text = "${prediction.level} (${pct}%)"
    },
    onWindowSkipped = { reason ->
        // Optional: surface this somewhere visible during testing, e.g. validationLabel.
        // Safe to ignore in production once things are working reliably.
    },
)
```

## 5. Feed real Presage samples into the accumulator

In your existing `bindSdk()`, inside the `if (metrics.hasCardio())` block, **add** these
two lines alongside your existing UI-update code (don't remove anything, just add):

```kotlin
if (metrics.hasCardio()) {
    val pulse = metrics.cardio.pulseRateList
        .lastOrNull { it.timestamp > 0 }
        ?.value
        ?.roundToInt()
    if (pulse != null) {
        heartRateLabel.text = "$pulse bpm"
        cardioAccumulator.onPulseRateSample(pulse.toDouble())   // <-- ADD THIS
    }
    metrics.cardio.arterialPressureTraceList.forEach { sample -> /* unchanged */ }
    metrics.cardio.hrvList.lastOrNull()?.let { hrv ->            // <-- CHANGED: was .rmssd?.let
        if (hrv.rmssd > 0) {
            hrvLabel.text = "${(hrv.rmssd * 10).roundToInt() / 10.0} ms"
        }
        cardioAccumulator.onHrvSample(hrv.sdnn, hrv.rmssd)        // <-- ADD THIS
    }
}
```

## 6. Start calibration when the user starts a session

In `startProcessing()`, right after `runCatching { sdk.start() }` succeeds (or simplest:
right alongside it), start our pipeline too:

```kotlin
private fun startProcessing() {
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        != PackageManager.PERMISSION_GRANTED
    ) {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        return
    }
    lifecycleScope.launch {
        resetMeasurementUi()
        runCatching { sdk.start() }
            .onSuccess { pipelineController.startCalibration() }   // <-- ADD THIS
            .onFailure {
                statusLabel.text = "Error: ${it.message ?: "Unknown"}"
            }
    }
}
```

And stop it when the session stops -- in `toggleProcessing()`'s `ProcessingStatus.RUNNING`
branch (where it calls `sdk.stop()`), also call `pipelineController.stop()`.

## What success looks like

Start a session same as before. The "Stress Level" card should now show:
1. `Calibrating... 59s left (stay relaxed)` counting down for ~60s
2. `Calibrated -- predicting...` briefly
3. Then real predictions every ~30s, e.g. `MODERATE (61%)` -- **not meaningful yet** since
   blink/EAR are still zeroed out (Milestone 3), but this proves Presage's real pulse/HRV
   data is flowing all the way through calibration and into the model correctly.

**Sanity check while testing**: if you deliberately breathe/move more to raise your heart
rate partway through a session, the predicted class should tend to shift away from
Relaxed, since `mean_hr_bpm`'s baseline-relative delta is one of only 3 real signals
reaching the model right now. If it never changes no matter what you do, something's wrong
in the wiring (check `onWindowSkipped` isn't firing constantly -- that means
`cardioAccumulator.hasEnoughDataForWindow` is never true, most likely the `sdnn`/`rmssd`
fields aren't populating, which would mean `MetricType.HRV` isn't actually being requested
-- double check `sdk.config.requestedMetrics` includes it, either via `cardioMetrics` or
explicitly).

## Next: Milestone 3

Wire `FaceEarExtractor` to a MediaPipe `FaceLandmarker` running against the same camera
feed, replacing the hardcoded `0f, 0f, 0f, 0f` in `StressPipelineController.rawFeaturesOrNull()`
with real `blink_rate_per_min`/`ear_mean`/`ear_std`/`ear_min` values -- this is the last
piece needed for genuinely meaningful predictions.
