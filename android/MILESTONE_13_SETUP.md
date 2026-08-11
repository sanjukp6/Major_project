# Milestone 13: opt-in AI Summary Reports (Google Gemini)

## What changed

A new, **off-by-default, opt-in** feature: generate a short plain-language summary of your
stress trends using Google's Gemini API. This is the one deliberate exception to the
"nothing ever leaves your phone" claim made everywhere else in the app (Welcome, Onboarding,
Settings' Privacy card) -- it only applies if you explicitly turn it on, and it only ever
sends the numeric aggregates already visible on the Trends screen (stress level, confidence,
timestamps). **It never sends video, images, or face landmarks** -- this app never persists
those anywhere to begin with, so there's nothing of that kind it could send even if it
wanted to.

**New files:**
- `AiReportSettings.kt` -- local (SharedPreferences) on/off toggle + API key storage, and
  the function that builds the exact text sent to Gemini
- `GeminiReportClient.kt` -- a minimal REST client using `HttpURLConnection` + `org.json`
  (both built into Android -- **no new Gradle dependency**)

**Changed files:**
- `SettingsActivity.kt` -- new "AI Summary Reports" section: an "Enable AI Summaries"
  toggle (off by default) and a "Gemini API key" row that opens a dialog to paste/update/
  clear the key. The Privacy card's copy was updated to disclose this one exception instead
  of making a blanket claim that would no longer be fully true once someone opts in.
- `TrendsActivity.kt` -- a new "AI Summary" card at the bottom, **only shown at all if the
  feature is enabled** (no upsell/nagging for people who haven't opted in). Has a
  "Generate AI Summary" button, a loading state, and shows the result with a "Regenerate"
  option.

## Where the API key lives -- important

**The key is entered by hand, once, directly in the app's Settings screen, and stored
locally on that device only.** It is never in source code, never committed to git, and I
never saw or handled the actual key value at any point while building this -- by design,
so a public GitHub repo can never leak it. Each person testing this (you and your teammate)
needs to enter your own key separately.

One honest caveat: it's stored in plain (unencrypted) `SharedPreferences`, not
`EncryptedSharedPreferences`. That's a reasonable tradeoff for a personal key you're pasting
in for your own on-device use, not something to rely on if this app ever shipped publicly
with a pre-loaded key (it doesn't -- there is none baked in).

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/AiReportSettings.kt` (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/GeminiReportClient.kt` (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/SettingsActivity.kt` (replace)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/TrendsActivity.kt` (replace)

## 2. Add the INTERNET permission

This is the first feature in the app that makes its own network call directly (Presage's
SDK handles its own networking separately). If `AndroidManifest.xml` doesn't already have
this, add it (outside the `<application>` tag):

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

If this is missing, the Gemini request will fail with a `SecurityException` at runtime, not
a build error -- easy to miss until you actually tap "Generate."

## 3. One thing to verify if it breaks: the model name

`GeminiReportClient.kt` calls the `gemini-3.6-flash` model, which was the current fast/cheap
model per `ai.google.dev`'s docs as of when this was written. Google renames/retires model
versions over time. **If "Generate AI Summary" fails with a 404-style error**, that's almost
certainly this -- check https://ai.google.dev/gemini-api/docs/models for the current model
name and update the `MODEL` constant at the top of `GeminiReportClient.kt`. Nothing else
about the client should need to change.

## What success looks like

1. Open Settings -- confirm "Enable AI Summaries" is **off** by default, and the Privacy
   card's text now mentions this feature as the one opt-in exception.
2. Turn the toggle on, tap "Gemini API key," paste in a real key, save.
3. Go to Trends -- a new "AI Summary" card should now appear at the bottom (it wasn't there
   before you enabled the toggle). Tap "Generate AI Summary."
4. After a few seconds, a short paragraph should appear summarizing your actual stress
   history for that period -- not placeholder text. Try "Regenerate" and switching
   Week/Month (should require generating again for the new period).
5. Turn the toggle back off in Settings, return to Trends -- confirm the AI Summary card is
   gone entirely, not just disabled-looking.
