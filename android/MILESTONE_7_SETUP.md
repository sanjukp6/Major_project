# Milestone 7: onboarding flow

## What changed

`OnboardingActivity.kt` — a new 3-step screen shown between Welcome and Home, implementing
the design from the claude.ai/design project "CalmSense onboarding flow" (read directly via
the DesignSync tool, not guessed):

1. **"No wires. No wearables. Just your camera."** — a scan-frame face icon (teal), explains
   what CalmSense reads.
2. **"Everything stays on your phone"** — a shield/checkmark icon (violet), on-device privacy
   reassurance.
3. **"One quick permission"** — a camera icon (mint), with the real "Allow Camera Access"
   button that requests `Manifest.permission.CAMERA`, plus a "Not now" skip link.

Step dots + a "Skip" link sit at the top (Skip jumps straight to step 3 — it skips the
explanation, not the permission ask). Screens fade/slide in on each step change, matching
the design's entry animation.

`WelcomeActivity.kt` changed too — "Get Started" now opens `OnboardingActivity` instead of
`HomeActivity` directly. Onboarding's permission button (or "Not now") is what actually
opens Home.

**No new Gradle dependencies** — everything here (`ValueAnimator`, `Canvas`/`Paint`,
gradients, blur, `registerForActivityResult`) is already used elsewhere in the app.

## 1. Copy the files in

Copy these into your project at the same paths (adjust the `package` line if needed, same
as always):

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/OnboardingActivity.kt` (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/WelcomeActivity.kt`
  (replace your existing copy — only the "Get Started" click listener changed)

## 2. Update `AndroidManifest.xml`

Add a new `<activity>` entry for `OnboardingActivity` (non-exported, no intent-filter —
`WelcomeActivity` stays the launcher):

```xml
<activity
    android:name=".OnboardingActivity"
    android:exported="false" />
```

(`WelcomeActivity`, `HomeActivity`, and `CaptureActivity`'s entries all stay as they are.)

## What success looks like

Launch the app: Welcome screen as before → tap "Get Started" → lands on the new
**Onboarding** screen (step 1 of 3, teal scan icon). Tap the circular arrow (or swipe isn't
needed, it's tap-only) to advance through steps 2 and 3. "Skip" from steps 1-2 jumps to step
3. On step 3, tapping "Allow Camera Access" should trigger the real Android camera
permission dialog — accepting or denying it, either way, lands you on Home. "Not now" skips
straight to Home without asking.

**If the icons look off** (missing corner brackets on step 1, wrong shield/camera shape),
that's hand-transcribed `Canvas`/`Path` drawing — screenshot what you see and I'll fix the
coordinates. If the scanline on step 1's face icon doesn't animate, same BlurMaskFilter
software-rendering caveat as the Welcome screen's pulse wave applies.
