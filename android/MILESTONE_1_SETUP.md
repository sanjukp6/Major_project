# Milestone 1: prove TFLite loads and runs

Goal: add our trained model to your already-working Presage quickstart project and prove
the whole plumbing works (Gradle dependency resolves, model loads from assets, inference
runs, output parses) using a hardcoded dummy input -- before wiring any real feature
extraction. Real features come in Milestone 2/3.

## 1. Copy files into your existing "Cool Vitals" project

From this repo's `android/app/src/main/...`, copy into your project at the *same relative
path* (adjust the package name below if yours differs from `com.majorpresage.stressassessment`):

- `kotlin/com/majorpresage/stressassessment/StressClassifier.kt`
- `kotlin/com/majorpresage/stressassessment/CalibrationSession.kt`
- `kotlin/com/majorpresage/stressassessment/FaceEarExtractor.kt` (not wired in yet -- Milestone 3)
- `assets/stress_classifier.tflite`
- `assets/face_landmarker.task` (not used yet -- Milestone 2/3)

If your project's package is `com.example.coolvitals` (from the quickstart default), either
rename these files' `package` line to match, or rename your project's package to
`com.majorpresage.stressassessment` -- your call, just keep it consistent.

## 2. Add two Gradle dependencies

In `app/build.gradle.kts`, add to the existing `dependencies` block (alongside the
`smartspectra` line already there):

```kotlin
implementation("org.tensorflow:tensorflow-lite:2.16.1")
implementation("com.google.mediapipe:tasks-vision:0.10.14")
```

(Check Maven Central for a newer stable version of either if these don't resolve --
they're just what was current knowledge at the time this was written.)

Also add this so the `.tflite`/`.task` asset files aren't compressed (TFLite needs to
memory-map them directly):

```kotlin
android {
    // ...existing config...
    androidResources {
        noCompress += listOf("tflite", "task")
    }
}
```

Sync Gradle. **Manual check**: `StressClassifier`, `CalibrationSession`, `Interpreter`
(from `org.tensorflow.lite`) should all resolve with no red underlines.

## 3. Add a smoke-test call in MainActivity.kt

Add a new property near your existing `sdk by lazy { ... }` line:

```kotlin
private lateinit var stressClassifier: StressClassifier
private lateinit var stressLevelLabel: TextView
```

In `onCreate()`, after `buildUi()`, initialize it and run one dummy prediction to prove
the whole chain works end to end:

```kotlin
stressClassifier = StressClassifier(this)

// Milestone 1 smoke test only -- NOT real features. Replace with real baseline-relative
// features in Milestone 3. Order: [blink_rate_per_min, ear_mean, ear_std, ear_min,
// mean_hr_bpm, sdnn_ms, rmssd_ms], all already baseline-relative (deltas from rest).
val dummyFeatures = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f)  // all-zero = "at baseline"
val prediction = stressClassifier.predict(dummyFeatures)
stressLevelLabel.text = "${prediction.level} (${(prediction.confidence * 100).toInt()}%)"
```

Add `stressLevelLabel` to the UI in `buildUi()`, following the exact same pattern as your
existing `hrvLabel`/`metricCard("HRV RMSSD", hrvLabel, MINT)` — e.g. add a new card:

```kotlin
stressLevelLabel = textView(sizeSp = 23f, color = TEXT_PRIMARY, bold = true)
panel.addView(metricCard("Stress Level", stressLevelLabel, VIOLET), matchWrapBottomMargin(dp(10)))
```

Free the interpreter's native memory in `onDestroy()`:

```kotlin
override fun onDestroy() {
    super.onDestroy()
    stressClassifier.close()
}
```

## What success looks like

Build and run on your device (same as the Presage quickstart). You should see everything
from before (camera preview, pulse/breathing/HRV/expression cards) **plus** a new "Stress
Level" card showing something like `RELAXED (94%)` — since an all-zero input (meaning "no
change from baseline") should predict Relaxed with high confidence, given `Relaxed` is
what a zero-delta window looks like in training. If it crashes on `StressClassifier(this)`,
the most likely cause is the `noCompress` setting from step 2 being missing (the asset
gets corrupted by compression) or the model file not actually landing in `assets/`.

## Next: Milestone 2

Once this works, next step is integrating MediaPipe's `FaceLandmarker` (Android Tasks API)
against `assets/face_landmarker.task`, running in parallel with the existing Presage
camera feed, to prove real face landmark detection works (debug-overlay the landmarks on
the preview, same purpose as Phase 1's `save_landmark_overlay` debug helper) before wiring
`FaceEarExtractor` to it for real `blink_rate_per_min`/`ear_mean`/`ear_std`/`ear_min`.
