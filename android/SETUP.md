# Setup: current state (supersedes MILESTONE_1_SETUP.md / MILESTONE_2_SETUP.md)

`MainActivity.kt` in this folder is now a **complete, ready-to-use file** — Milestones 1+2
fully combined and wired, built on top of Presage's own quickstart demo. You don't need to
manually apply diffs anymore; just drop this file in.

## What to do

1. **Copy every file** from `android/app/src/main/` into your existing Cool Vitals project
   at the same relative path, replacing your existing `MainActivity.kt` entirely:
   - `kotlin/com/majorpresage/stressassessment/MainActivity.kt` (replaces your file)
   - `kotlin/com/majorpresage/stressassessment/StressClassifier.kt`
   - `kotlin/com/majorpresage/stressassessment/CalibrationSession.kt`
   - `kotlin/com/majorpresage/stressassessment/PresageCardioAccumulator.kt`
   - `kotlin/com/majorpresage/stressassessment/StressPipelineController.kt`
   - `kotlin/com/majorpresage/stressassessment/FaceEarExtractor.kt` (not used yet, copy anyway)
   - `assets/stress_classifier.tflite`
   - `assets/face_landmarker.task` (not used yet)

2. **If your project's package is `com.example.coolvitals`** (the quickstart default),
   change the `package` line at the top of all 6 `.kt` files to match, instead of
   `com.majorpresage.stressassessment`.

3. **Put your real API key back in** — `MainActivity.kt`'s `API_KEY = "YOUR_API_KEY"`
   constant needs your actual key (I don't have it and shouldn't).

4. **Edit `app/build.gradle.kts`**: add to the existing `dependencies { }` block:
   ```kotlin
   implementation("org.tensorflow:tensorflow-lite:2.16.1")
   ```
   and inside the `android { }` block:
   ```kotlin
   androidResources {
       noCompress += listOf("tflite", "task")
   }
   ```
   Sync Gradle.

5. **Build and run** on a physical device, same as before.

## What should happen

Everything from the original quickstart (camera preview, pulse/breathing/HRV/expression
cards) **plus** a new "Stress Level" card that:
1. Shows `Calibrating... 59s left` counting down for ~60s after you tap Start
2. Switches to `Calibrated -- predicting...`
3. Then shows real predictions every ~30s, e.g. `MODERATE (61%)`

**Not meaningful yet** — only 3 of 7 features are real (mean_hr_bpm/sdnn_ms/rmssd_ms from
Presage); blink/EAR are hardcoded to 0. This proves the Presage → calibration → TFLite
pipeline works end to end. Sanity check: deliberately raise your heart rate mid-session
(e.g. a few jumping jacks) — the predicted class should tend to shift away from Relaxed.

**If it doesn't build**, paste the exact error and I'll fix it. **If `onWindowSkipped`
seems to fire constantly** (stress level stays on "Calibrating" forever, or never leaves
the placeholder), check that `sdk.config.requestedMetrics` is actually returning HRV
values -- `SmartSpectraConfig.cardioMetrics` should include it by default (confirmed by
your earlier screenshot showing live HRV RMSSD), but if not, add `MetricType.HRV`
explicitly to the list.

## Blocked: Milestone 3 (real blink/EAR features)

I need one thing from you before I can implement this correctly instead of guessing.

There are two ways to get real `blink_rate_per_min`/`ear_mean`/`ear_std`/`ear_min`:

**Option A (preferred, avoids a real crash risk)**: use Presage's own `Face.landmarksList`
output — it's already running on the camera session Presage owns, so there's no conflict.
But I need the actual landmark index scheme (which point index is which part of the eye)
to compute EAR correctly. **In Android Studio, open the `Landmarks` class** (Ctrl+Click on
`landmarksList` inside `metrics.face`, or search "Landmarks" in the project) and tell me:
does it have named fields (like `leftEyeOuter`, `rightEyeInner`, etc.), or just a flat
`valueList: List<Float>` of raw coordinates? If it's a flat list, check if Presage's docs
site (or a "face landmark reference" they mention) documents what each index number means
— screenshot or paste whatever you find.

**Option B (real risk)**: run our own separate MediaPipe FaceLandmarker + camera capture
in parallel with Presage's. Android generally only allows one active capture session per
camera at a time, so this would likely crash at runtime with a "camera busy" error unless
Presage's `imageOutputEnabled = true` config shares frames with us (unconfirmed exact API).
Not implementing this until Option A is ruled out or the frame-sharing API is confirmed.

Once I know which path is viable, I'll write `Milestone 3` and wire it into
`StressPipelineController.rawFeaturesOrNull()`, replacing the hardcoded `0f, 0f, 0f, 0f`.
