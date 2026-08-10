# Milestone 5: welcome/intro screen

## What changed

`WelcomeActivity.kt` — a new screen shown before Home, implementing the design from the
claude.ai/design project "CalmSense app welcome screen" (read directly via the DesignSync
tool, not guessed): a three-stop dark gradient background, a slow-breathing ambient glow,
an animated pulse waveform (gradient-stroked, with a glowing dash that traces along the
path on a loop), the "CalmSense" headline + tagline, a privacy-reassurance pill with a
shield/checkmark icon, and a white "Get Started" button with a press animation. Everything
fades/slides in on a staggered delay when the screen opens.

This is now the app's **launcher screen** — tapping "Get Started" opens `HomeActivity` and
finishes `WelcomeActivity`, so the back button from Home exits the app rather than
returning to Welcome.

**No new Gradle dependencies** — everything here (`ValueAnimator`, `Canvas`/`Paint`,
gradients, blur) is built into the Android framework, nothing new to add to
`build.gradle.kts`.

## 1. Copy the file in

Copy `android/app/src/main/kotlin/com/majorpresage/stressassessment/WelcomeActivity.kt`
into your project at the same path (adjust the `package` line if needed, same as always).

`Theme.kt` also changed (added one new color constant) — copy that in again too, replacing
your existing copy.

## 2. Update `AndroidManifest.xml`

Find the `<activity>` entry that currently has the launcher `<intent-filter>`
(`android:name=".HomeActivity"`, from Milestone 4). Change it to `.WelcomeActivity`, and
move the `<intent-filter>` block (the `MAIN`/`LAUNCHER` bit) so `WelcomeActivity` has it
instead of `HomeActivity`:

```xml
<activity
    android:name=".WelcomeActivity"
    android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
</activity>
<activity
    android:name=".HomeActivity"
    android:exported="false" />
```

(`CaptureActivity`'s entry from Milestone 4 stays as-is.)

## What success looks like

Launch the app: you land on the new **Welcome screen** — animated pulse waveform, glow,
"CalmSense" title fading in, then the privacy pill and "Get Started" button. Tap "Get
Started" → lands on Home (history + "New Assessment"), same as Milestone 4. Pressing back
from Home should exit the app, not return to Welcome.

**If the pulse waveform animation looks wrong or doesn't render** (blank space where it
should be), that's the one genuinely novel piece here — custom `View` drawing with
`BlurMaskFilter` for the glow, which requires software rendering
(`setLayerType(LAYER_TYPE_SOFTWARE, ...)`, already set in the code) and can behave
differently across devices/GPU drivers. Screenshot what you see and I'll debug from there.
