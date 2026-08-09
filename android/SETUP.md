# Setup: current state (supersedes MILESTONE_1_SETUP.md / MILESTONE_2_SETUP.md)

`MainActivity.kt` in this folder is now a **complete, ready-to-use file** — Milestones 1,
2, and 3 fully combined and wired, built on top of Presage's own quickstart demo. You
don't need to manually apply diffs anymore; just drop this file in.

## What to do

1. **Copy every file** from `android/app/src/main/` into your existing Cool Vitals project
   at the same relative path, replacing your existing `MainActivity.kt` entirely:
   - `kotlin/com/majorpresage/stressassessment/MainActivity.kt` (replaces your file)
   - `kotlin/com/majorpresage/stressassessment/StressClassifier.kt`
   - `kotlin/com/majorpresage/stressassessment/CalibrationSession.kt`
   - `kotlin/com/majorpresage/stressassessment/PresageCardioAccumulator.kt`
   - `kotlin/com/majorpresage/stressassessment/StressPipelineController.kt`
   - `kotlin/com/majorpresage/stressassessment/FaceEarExtractor.kt`
   - `assets/stress_classifier.tflite`
   - `assets/face_landmarker.task` (still unused — see note at the bottom)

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

**All 7 features are now real** — mean_hr_bpm/sdnn_ms/rmssd_ms from Presage's cardio
metrics, and blink_rate_per_min/ear_mean/ear_std/ear_min computed from Presage's own face
landmarks via `FaceEarExtractor` (see "Milestone 3" below for how this was resolved).
Sanity checks: deliberately raise your heart rate mid-session (e.g. a few jumping jacks) —
the predicted class should tend to shift away from Relaxed. Deliberately blink rapidly or
squint for a stretch — same expected direction of effect via the EAR features now that
they're live instead of hardcoded to 0.

**If it doesn't build**, paste the exact error and I'll fix it. **If `onWindowSkipped`
seems to fire constantly** (stress level stays on "Calibrating" forever, or never leaves
the placeholder), it now means EITHER no cardio signal OR no face-landmark signal that
window (`rawFeaturesOrNull()` requires both) — check that `sdk.config.requestedMetrics`
is actually returning HRV values (confirmed by your earlier screenshot showing live HRV
RMSSD), and check that your face stays in frame (landmarks are frame-driven, so losing
face tracking for a whole ~30s window will skip it).

## Milestone 3: real blink/EAR features -- resolved

Resolved from Presage's own public docs and source (not guessed, not from Android
Studio's "Go to declaration"): cloned `github.com/Presage-Security/SmartSpectra` directly
and read `android/docs/metrics.md`, `docs/data-types.md`, and
`docs/model-cards-and-limitations.md`, plus the real demo app's
`checkup/CheckupFragment.kt` (which already consumes `landmarksList` for a face-mesh
overlay) to confirm the real, working usage pattern.

**Answer to the original question**: `Landmarks.valueList` is **`List<Point2dFloat>`**
(named `x`/`y: Float` fields) -- not a flat `List<Float>` as originally suspected. There
are 478 points per sample, in **pixel coordinates**, using the **same numbering as
MediaPipe's face landmark mesh** (Presage's own model-card doc links the identical
MediaPipe reference image `face_mesh.py` was built against). That means
`FaceEarExtractor`'s existing `RIGHT_EYE_EAR_IDX`/`LEFT_EYE_EAR_IDX` constants apply
directly, with zero remapping -- Option A from the original brief turned out to be not
just viable but a clean 1:1 match. Option B (a second parallel MediaPipe camera session)
was never needed.

One thing worth knowing since it's not obvious from a quick read of the SDK: face
landmarks only populate if you explicitly request `MetricType.FACE_LANDMARKS` (same
"empty unless requested" rule the docs describe for cardio fields) -- `MainActivity.kt`'s
`requestedMetrics` now includes it. We deliberately did **not** request `BLINKING`, since
we compute blinks ourselves from EAR to stay numerically identical to the Python training
pipeline (Presage's own blink detector would use different, undocumented internal logic).

**Implementation notes** (both documented in code, flagging here too since they're real
assumptions, not certainties):
- Landmarks are a frame-driven trace (~30Hz per Presage's docs, not a fixed rate) --
  `bindSdk()` iterates every new sample in `metrics.face.landmarksList` by timestamp
  (matching the existing pattern for chest/abdomen/pressure traces) rather than using
  `lastOrNull()`, since `LiveData` can coalesce updates and a naive latest-only read would
  drop frames short blink detection (min ~0.1s) depends on.
- `StressPipelineController` assumes a flat 30Hz sample rate when converting
  `FaceEarExtractor.MIN_CONSEC_SEC` to a frame count (`FACE_SAMPLE_FPS_HZ` constant). This
  is Presage's documented upper bound, not a guaranteed exact rate -- if on-device testing
  shows blink counts look systematically off, measure real inter-sample timestamp deltas
  instead of trusting this constant.
- If a window has zero usable face-landmark samples (face out of frame the whole time),
  the window is skipped entirely (same treatment as no cardio signal) rather than feeding
  the model `NaN` ear stats, which would silently corrupt the prediction instead of
  visibly failing.

`assets/face_landmarker.task` (the standalone MediaPipe model file) is still unused and
can be deleted from the project if you want to trim APK size -- it was only ever needed
for Option B, which turned out to be unnecessary.
