# Milestone 16: real design for the Guided Meditation screen

## What changed

`RecommendationActivity.kt`'s guided-meditation view (`buildMeditateScreen()` and friends)
has been rebuilt to match the actual design from claude.ai/design project "CalmSense
onboarding flow", file "CalmSense Meditation.dc.html", read directly via the DesignSync
tool -- Milestone 15 shipped this screen hand-built without a mockup; this replaces it with
the real one.

**What's different from Milestone 15's version:**
- The single flat circle icon is now a proper two-layer glowing "orb": a blurred halo behind
  a bordered core, same heart glyph inside, matching the design's `halo`/`core` layers.
- The orb now animates differently per state: a gentle pulse while writing, a slower wider
  "breathing" swing while playing (matching the design's `slowpulse`/`slowbreath`
  keyframes), and a static dimmed look for the error state -- instead of one generic pulse
  used everywhere.
- The "Playing…" label is now small caps in the level's accent color (matching the design),
  positioned right below the orb, above the captions.
- Captions now fade in one paragraph at a time (staggered ~120ms each) instead of appearing
  as one flat block of text, and the caption scroll area has a soft fade at its top/bottom
  edges (`isVerticalFadingEdgeEnabled`) instead of a hard cutoff.
- The error state's "Try again" button and message layout now match the design's centered
  composition with a max-width message, rather than the previous simpler layout.
- A "Stop" link is now correctly absent from the writing state (matching the design -- it's
  only present in the playing and error states, since the writing state is brief enough not
  to need an exit).

The design's "demo level switcher" and inline error-trigger button are prototype-only
controls (their own code comment says so, same pattern as every other imported screen) --
not ported. This screen already gets its real level from the Intent extras like the rest of
`RecommendationActivity`.

**No new files, no new Gradle dependencies, no manifest changes.**

## 1. Copy the file in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/RecommendationActivity.kt`
  (replace)

## What success looks like

Same functional flow as Milestone 15 (AI Summaries must be on with a key saved to see the
meditation option at all), but visually: the orb should now clearly read as a glowing circle
with a soft halo behind it, not a flat bordered dot. Watch the difference between the
writing state's quicker pulse and the playing state's slower, wider "breathing" swing.
During playback, captions should visibly fade in one paragraph at a time as you scroll, with
soft fades at the top/bottom of the scrollable area rather than text getting sharply cut off.
Trigger an error (airplane mode) and confirm the error layout looks calm and centered, not
like a warning screen.
