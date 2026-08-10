# Milestone 4: multi-screen UI + local history storage

## What changed

The app is no longer a single screen. `MainActivity.kt` is gone, replaced by:
- **`HomeActivity.kt`** — new launcher screen. Shows saved assessment history, has a
  "New Assessment" button.
- **`CaptureActivity.kt`** — the old MainActivity's entire live-capture flow (Presage
  camera, calibration, TFLite prediction), now reached via "New Assessment" from Home, and
  returns to Home via the normal system back button (no custom code needed for that).
- **`Theme.kt`** — shared color constants, so both screens look consistent.
- **`AssessmentResult.kt` / `AssessmentDao.kt` / `AppDatabase.kt`** — Room (SQLite) local
  storage. Every prediction `CaptureActivity` makes now gets saved on-device automatically
  (see `savePrediction()` in `CaptureActivity.kt`). No backend, no network — matches the
  project's on-device-only design.

## 1. Update your project's files

Delete your existing `MainActivity.kt`. Copy in these 8 files from
`android/app/src/main/kotlin/com/majorpresage/stressassessment/`:
`HomeActivity.kt`, `CaptureActivity.kt`, `Theme.kt`, `AssessmentResult.kt`,
`AssessmentDao.kt`, `AppDatabase.kt`, plus the existing (unchanged)
`StressClassifier.kt`, `CalibrationSession.kt`, `PresageCardioAccumulator.kt`,
`StressPipelineController.kt`, `FaceEarExtractor.kt`.

If your package isn't `com.majorpresage.stressassessment`, update the `package` line in
all of them to match, same as before.

## 2. Add Room to Gradle

This is the part most likely to need a version tweak — Room needs an annotation-processor
plugin (KSP) whose version must match your project's Kotlin version exactly. If Gradle
sync fails on the KSP line specifically, that's almost certainly why — check what Kotlin
version your project uses and find the matching KSP version at
`github.com/google/ksp/releases` (format is `<kotlin-version>-<ksp-version>`).

**In your root-level `build.gradle.kts`** (the one with the `plugins { }` block that
declares AGP/Kotlin), add:
```kotlin
id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false  // match your Kotlin version -- see note above
```

**In `app/build.gradle.kts`**, add to the `plugins { }` block:
```kotlin
id("com.google.devtools.ksp")
```
And add to the `dependencies { }` block:
```kotlin
implementation("androidx.room:room-runtime:2.6.1")
implementation("androidx.room:room-ktx:2.6.1")
ksp("androidx.room:room-compiler:2.6.1")
```
Sync Gradle.

## 3. Update `AndroidManifest.xml`

Find the `<activity>` entry that currently has the launcher `<intent-filter>` (it'll have
`android:name=".MainActivity"` or similar, with `<action android:name="android.intent.action.MAIN" />`
and `<category android:name="android.intent.category.LAUNCHER" />` inside it). Change:
- `android:name=".MainActivity"` → `android:name=".HomeActivity"`

Then add a new entry for the capture screen, right after it:
```xml
<activity
    android:name=".CaptureActivity"
    android:exported="false" />
```

## What success looks like

Launch the app: you land on a new **Home screen** (title, "New Assessment" button, empty
"History" section). Tap "New Assessment" → the familiar capture screen (camera preview,
calibration, live predictions) opens. Do a session, tap the system back button (or the
existing Stop button then back) → you're back on Home, and **the History list now shows
the predictions from that session**, most recent first, color-coded by stress level.

**If build fails on the KSP/Room lines**, that's the one genuinely fragile part of this
change — paste the exact error and I'll help match the right KSP version to your Kotlin
version. Everything else (the two Activities, Theme, database classes) is plain Kotlin/
Android code with no version-sensitive dependencies, so it should compile cleanly the same
way `CaptureActivity`'s logic already did in the last build verification.
