# Milestone 11: post-reading recommendation + breathing exercise

## What changed

`RecommendationActivity.kt` — a new screen shown automatically right after a capture
session ends, implementing the design from claude.ai/design project "CalmSense onboarding
flow" (file "CalmSense Recommendation.dc.html"), read directly via the DesignSync tool, not
guessed:

- A recap pill showing the just-measured level + confidence, colored to match.
- A recommendation card, copy tailored to the level:
  - **Relaxed**: affirming, no exercise pushed.
  - **Moderate** / **High**: a gentle or more direct nudge with a "Start Breathing
    Exercise" button.
- Tapping that button starts a real guided breathing exercise: a circle that visually
  expands/holds/contracts on a 4s-in / 4s-hold / 6s-out rhythm for 4 cycles, with the word
  ("Breathe in" / "Hold" / "Breathe out") and a cycle counter, and a "Skip" link to end
  early.
- "Back to Home" always exits back to Home (primary button when there's no exercise offered,
  secondary/outlined when there is, matching the design).

**This is wired to the real just-completed prediction, not the design's "demo level
switcher"** (that switcher is explicitly prototype-only per its own header comment, so it
was intentionally not ported). `CaptureActivity.kt` changed: stopping a running session
(once at least one prediction has landed) now launches `RecommendationActivity` with that
prediction's level + confidence and finishes `CaptureActivity`, instead of just returning to
Home. Stopping before any prediction lands (e.g. during calibration) still just returns to
Home as before — there's nothing to hand off yet.

**No new Gradle dependencies.**

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/RecommendationActivity.kt`
  (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/CaptureActivity.kt`
  (replace — only the stop-handling and a couple of new fields changed)

## 2. Update `AndroidManifest.xml`

Add a new `<activity>` entry (non-exported, no intent-filter):

```xml
<activity
    android:name=".RecommendationActivity"
    android:exported="false" />
```

## What success looks like

Start a capture session, let it run past calibration until at least one prediction shows
up, then tap Stop. Instead of landing back on Home, you should land on the new
Recommendation screen showing your actual level and confidence. If the result was
Moderate or High, tap "Start Breathing Exercise" and confirm the circle visibly grows,
holds, then shrinks over roughly a 14-second cycle, repeating 4 times, then automatically
returns to the recommendation card. "Skip" during the exercise should return immediately.
"Back to Home" (from either state) should land on Home with the new reading already showing
in Latest Reading/History. Stopping a session *before* any prediction has landed should
just return to Home directly, same as before this milestone.
