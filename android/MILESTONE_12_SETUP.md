# Milestone 12: custom app icon

## What changed

The app has never had a real launcher icon — there's no `res/mipmap` anywhere in this repo,
so it's been shipping with whatever default icon came from the Presage SmartSpectra
quickstart project it was folded into. This adds a real CalmSense-branded one.

**Design**: the same pulse waveform from the Welcome screen (`WelcomeActivity.kt`'s
`PulseWaveView`), rescaled into the icon's coordinate space and centered in the safe zone,
with the same teal→violet→mint gradient the rest of the app uses, on the app's core dark
background gradient. The idea is "this squiggle = CalmSense" — the same shape shows up on
both the launcher and the first screen you see after opening the app.

**New files** (all vector drawables — no new dependencies):
- `res/drawable/ic_launcher_background.xml` — the dark gradient background layer
- `res/drawable/ic_launcher_foreground.xml` — the gradient pulse waveform
- `res/drawable/ic_launcher_monochrome.xml` — a flat-white version for Android 13+'s themed
  icons (tinted to match the user's wallpaper) — themed icons only support one color, so no
  gradient here
- `res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` — the adaptive-icon
  wrappers combining the three layers above

## Why this needs one step in Android Studio (not just a copy-paste)

I can author vector artwork here, but I can't generate the actual raster PNG icon files —
older Android versions (pre-8.0/API 26, a shrinking but real slice of devices) don't support
adaptive/vector icons and need real `.png` files at 5 different pixel densities
(`mipmap-mdpi` through `mipmap-xxxhdpi`), plus the Play Store listing wants a 512x512 PNG.
Generating those by hand isn't something I can do without image tooling, and it isn't
something you'd want done by hand anyway — **Android Studio's Image Asset tool exists
specifically for this** and takes 30 seconds:

## 1. Copy the vector files in

Copy these four new files into your project at the same paths:
- `res/drawable/ic_launcher_background.xml`
- `res/drawable/ic_launcher_foreground.xml`
- `res/drawable/ic_launcher_monochrome.xml`
- `res/mipmap-anydpi-v26/ic_launcher.xml`
- `res/mipmap-anydpi-v26/ic_launcher_round.xml`

## 2. Run Image Asset Studio to generate everything else

In Android Studio: right-click `app/res` → **New → Image Asset**. Choose **Launcher Icons
(Adaptive and Legacy)**. On the **Foreground Layer** tab, set source to "Image" and pick
`ic_launcher_foreground.xml`. On the **Background Layer** tab, do the same with
`ic_launcher_background.xml`. Leave everything else default and click **Next → Finish**.
This regenerates every legacy PNG density automatically from the vectors you just copied in
— it will likely ask to overwrite the existing `ic_launcher.xml`/`ic_launcher_round.xml` in
`mipmap-anydpi-v26`; that's fine, it'll produce the same result (or you can keep the ones I
wrote by hand — either way works).

## 3. Verify the manifest

`AndroidManifest.xml`'s `<application>` tag should already reference
`android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher_round"`
(standard names, almost certainly already there from the original scaffold) — no change
needed unless it's pointing somewhere else.

## What success looks like

After running Image Asset Studio and rebuilding: the app's launcher icon on the home
screen/app drawer should show the teal-violet-mint pulse waveform on a dark background,
correctly masked to whatever icon shape your launcher uses (circle, squircle, etc.) — not
the generic default icon from before. On Android 13+, try switching to a themed-icon
launcher (e.g. Pixel Launcher's "Themed icons" toggle) and confirm it shows a single-color
tinted version instead of breaking or disappearing.
