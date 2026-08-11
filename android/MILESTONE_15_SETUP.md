# Milestone 15: AI-generated guided meditation (Medito-inspired)

## What changed

Inspired by Medito's core "guided meditation" feature -- since we can't bundle real
recorded audio, this asks Gemini to write a short (~60-90 second) spoken meditation script
tailored to the reading, then reads it aloud with **Android's built-in `TextToSpeech`
engine**. No audio files, no new Gradle dependency, no new permission.

Only shows up when AI Summary Reports is enabled with a saved key (same opt-in gate as
everything else AI-powered in this app -- see `MILESTONE_13_SETUP.md`). On Recommendation:

- **Relaxed** (no breathing exercise offered): "Try a Guided Meditation" becomes the primary
  button.
- **Moderate/High**: a secondary "Or try a guided meditation" link appears below the
  existing "Start Breathing Exercise" button -- both options available.

Tapping it: shows "Writing your meditation…" briefly, then switches to a calm full-screen
view with a soft pulsing icon, "Playing…" label, the script shown as scrollable captions
(both for accessibility and so the feature visibly works even if a device's TTS voice is
missing/broken), and a "Stop" button. It auto-returns to the recommendation screen when
narration finishes.

**Unlike the personalized-tip upgrade from Milestone 14, this is a deliberate user-triggered
action** (a button tap), so if generation fails, it shows a real inline error + "Try again"
button -- same pattern as Trends' "Generate" button, not the silent-fallback pattern used
for the automatic personalized tip.

The Gemini prompt for this (`AiReportSettings.buildGuidedMeditationPrompt`) is deliberately
strict about plain prose only -- no markdown, no bracketed stage directions like
"(pause)" -- because unlike the other two prompts, this output gets spoken aloud literally
by TTS. Anything Gemini added outside plain sentences would be read as literal words.

**No new files** beyond what Milestone 13/14 already added -- one new function in
`AiReportSettings.kt`, the rest is in `RecommendationActivity.kt`.

## 1. Copy the file in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/RecommendationActivity.kt`
  (replace)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/AiReportSettings.kt`
  (replace -- one new function added)

## What success looks like

With AI Summaries **on** and a valid key saved, take a reading and land on Recommendation:

- If Relaxed: confirm "Try a Guided Meditation" appears as the main button (no breathing
  exercise for this level).
- If Moderate/High: confirm both "Start Breathing Exercise" and "Or try a guided
  meditation" are visible.
- Tap the meditation option: confirm you briefly see "Writing your meditation…", then a
  calm screen with a pulsing circle, "Playing…", and captions -- and that you can actually
  **hear** the device speak the script aloud (TTS requires a voice/language pack installed;
  most devices have this by default, but if audio doesn't play, check
  Settings > System > Languages & input > Text-to-speech on the test device).
- Let it play to the end -- should auto-return to the recommendation screen. Try "Stop"
  mid-playback too -- narration should cut off immediately and return you to Recommendation.
- Turn airplane mode on and try again -- should show a real error message with a working
  "Try again" button, not a silent failure (this is the one AI feature in the app that's
  supposed to show errors, since it's a direct button tap).

With AI Summaries **off**: confirm neither meditation option appears anywhere on the screen.
