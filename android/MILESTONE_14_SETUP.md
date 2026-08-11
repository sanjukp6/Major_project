# Milestone 14: AI-personalized recommendation tips

## What changed

`RecommendationActivity.kt` now upgrades itself when the opt-in AI Summary Reports feature
is enabled (Settings -- see `MILESTONE_13_SETUP.md`). Nothing changes for anyone who hasn't
turned that on -- this screen behaves exactly as before, three fixed per-level blurbs.

When it **is** enabled:
1. The screen still shows the static per-level copy immediately, same as always -- it never
   waits on a network call or shows a loading spinner here.
2. In the background, it asks Gemini for a short, one-off, personalized tip based on the
   actual reading (level + confidence) and up to 8 of the user's most recent prior readings
   (for light trend context, e.g. "you've had a few Moderate days in a row").
3. If that succeeds, the body text quietly cross-fades to the personalized version and a
   small "PERSONALIZED FOR YOU" label appears above it.
4. **If it fails for any reason (no internet, bad key, API error), it fails silently** --
   the static copy just stays put. This screen never shows an error banner, unlike Trends'
   "Generate" button, since this happens automatically rather than from a deliberate tap and
   an error here would just be alarming noise right after someone's stress reading.

The CTA button ("Start Breathing Exercise") and whether it appears at all are **not**
touched by this -- that's still the same rule-based logic as before (Relaxed = no exercise
offered, Moderate/High = offered). Only the narrative headline/body text can be
personalized, never the app's actual behavior.

**New**: `AiReportSettings.buildRecommendationPrompt()` -- a second prompt-builder alongside
the existing trends one, tailored for a single-reading tip instead of a multi-day summary.

**No new files, no new Gradle dependencies, no manifest changes** -- this reuses the exact
`AiReportSettings`/`GeminiReportClient` plumbing from Milestone 13.

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/RecommendationActivity.kt`
  (replace)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/AiReportSettings.kt`
  (replace -- one new function added, nothing else changed)

## What success looks like

**With AI Summaries off** (default): take a reading, land on Recommendation -- should look
and behave identically to before this milestone.

**With AI Summaries on and a valid key saved**: take a reading, land on Recommendation --
the static text shows first as always, then within a few seconds the body text should
visibly cross-fade to a different, more personalized-sounding message, with a small
"PERSONALIZED FOR YOU" label appearing above it. Take a couple more readings in a row and
confirm the tips vary and occasionally reference "a few readings in a row" type context
once there's real history. Try it with airplane mode on (or an invalid key) -- confirm the
screen just quietly keeps the static copy with no error shown anywhere.
