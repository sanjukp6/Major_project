# Milestone 9: error / empty-state polish

## What changed

No new screens this time -- three small, honest fixes to existing screens:

**`CaptureActivity.kt`**
- **Camera permission denied** used to just rewrite the status pill to "Status: Camera
  required" with no way to recover. Now a real full-screen overlay explains why the camera
  is needed and offers a working "Grant Camera Access" button. If the user has permanently
  denied it (picked "Don't ask again", or the OS won't show the rationale anymore), the
  button becomes "Open Settings" and takes them straight to the app's system permission
  page instead of silently re-prompting for nothing.
- **No face detected**: while a session is RUNNING, if no new face-landmark frame has
  arrived in the last 3 seconds, an amber hint pill appears ("No face detected — center
  your face in frame") near the top of the preview. Previously the metric cards just
  silently froze on stale numbers with no explanation.

**`HomeActivity.kt`**
- The "History" section header no longer floats over an empty list. With 0 or 1 total
  assessments (the one, if any, is already shown in the Latest Reading card), the whole
  History section is hidden instead of showing a heading with nothing under it.

No new Gradle dependencies, no manifest changes -- just replace these two files.

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/CaptureActivity.kt`
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/HomeActivity.kt`

## What success looks like

- Fresh install (or after revoking camera permission in system settings): open Capture, tap
  Start, deny the camera permission prompt → a full overlay appears explaining why the
  camera's needed, with a working retry button. Deny it twice (or check "Don't ask again")
  → the button becomes "Open Settings" and actually opens the app's permission page.
- During a running session, cover the camera or step out of frame for a few seconds → the
  amber "No face detected" pill should appear near the top, then disappear once your face
  is back in frame.
- On a clean install with zero saved assessments, Home should show "No assessments yet..."
  in the Latest Reading card and **no** "History" heading below it at all. After your first
  saved reading, still no History section (it's the only one, shown in Latest Reading).
  After a second reading, History should reappear with the older one in it.
