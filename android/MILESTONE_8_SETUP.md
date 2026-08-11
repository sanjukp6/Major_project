# Milestone 8: settings screen

## What changed

`SettingsActivity.kt` — a new screen reached from Home's settings icon, implementing the
design from the claude.ai/design project "CalmSense onboarding flow" (file
"CalmSense Settings.dc.html"), read directly via the DesignSync tool, not guessed:

- **Your Data**: "Clear assessment history" (with a real confirm dialog — deletes every
  saved reading via `AssessmentDao.clearAll()`) and "Recalibrate baseline" (informational —
  see below).
- **Privacy**: a static reassurance card, same trust message as Welcome/Onboarding.
- **About**: "How CalmSense works" (relaunches `OnboardingActivity` for real) and a static
  "App version" row.

Unlike the design's mock version (which just shows toast text for everything), the actions
here are real: history really gets cleared from Room, and the onboarding replay really
launches that screen. **"Recalibrate baseline" is intentionally informational only** —
calibration (`CalibrationSession.kt`) is entirely in-memory and already redone from scratch
every time a capture session starts, so there's no persisted baseline to reset. Tapping it
just explains that.

`HomeActivity.kt` changed too — the settings icon (previously a visual-only stub) now
actually opens `SettingsActivity`.

**No new Gradle dependencies.**

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/SettingsActivity.kt` (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/HomeActivity.kt` (replace —
  only the settings button's click wiring changed)

## 2. Update `AndroidManifest.xml`

Add a new `<activity>` entry (non-exported, no intent-filter):

```xml
<activity
    android:name=".SettingsActivity"
    android:exported="false" />
```

## What success looks like

From Home, tap the settings icon (top-right) → lands on Settings. "Clear assessment
history" shows a bottom confirm dialog; confirming actually empties the history list back
on Home. "Recalibrate baseline" shows a small toast explaining calibration is automatic.
"How CalmSense works" relaunches the 3-step onboarding flow. Back arrow returns to Home.

**If the row icons look a little rough** (trash can, refresh arrows) — those are
intentionally simplified hand-drawn glyphs, not exact SVG ports like the Welcome/Onboarding
hero icons, so some visual looseness at that size is expected, not a bug. Screenshot if
anything looks structurally wrong (e.g. an icon not rendering at all) and I'll look at it.
