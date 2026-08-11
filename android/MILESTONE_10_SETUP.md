# Milestone 10: trends screen

## What changed

`TrendsActivity.kt` — a new screen reached from a new trends icon on Home's header (next to
Settings), implementing the design from the claude.ai/design project "CalmSense onboarding
flow" (file "CalmSense Trends.dc.html"), read directly via the DesignSync tool, not guessed:

- **Week / Month segmented control** at the top of the scrollable body.
- **Summary row**: Average level for the period, total Readings, and a Trend indicator
  (Improving / Steady / Rising, comparing the period to the one before it).
- **Line chart**: stress level over time, colored per-level (mint/amber/coral), with day
  labels (Week) or week labels (Month) along the bottom.
- **Level breakdown**: a segmented bar + legend showing the % split of Relaxed/Moderate/High
  readings in the period.

**Unlike the design's hard-coded mock data, every number here is computed from real Room
history** (`AssessmentDao.getAll()`, loaded once and cached, re-aggregated locally on every
Week/Month toggle — no repeat DB hits). Days or weeks with zero readings are simply skipped
in the chart rather than faked as a flat line, and if the whole selected period has no
readings at all, the chart+breakdown section is replaced with an honest "Not enough readings
yet" empty state instead of showing an empty chart.

`HomeActivity.kt` changed too — added a new trends icon button in the header (next to the
existing settings icon) that opens `TrendsActivity`.

**New file**: `res/drawable/ic_trends.xml` (Feather "trending-up" icon, same styling as the
existing settings icon).

**No new Gradle dependencies.**

## 1. Copy the files in

- `android/app/src/main/kotlin/com/majorpresage/stressassessment/TrendsActivity.kt` (new)
- `android/app/src/main/res/drawable/ic_trends.xml` (new)
- `android/app/src/main/kotlin/com/majorpresage/stressassessment/HomeActivity.kt` (replace —
  only the header row's button list changed)

## 2. Update `AndroidManifest.xml`

Add a new `<activity>` entry (non-exported, no intent-filter):

```xml
<activity
    android:name=".TrendsActivity"
    android:exported="false" />
```

## What success looks like

On Home, a new icon appears left of the settings icon in the header — tapping it opens
Trends. With fewer than a handful of saved assessments, you'll likely see the "Not enough
readings yet" empty state under the summary row (Readings count will still show correctly,
Average/Trend show "--"/"No data" when there's truly nothing in the period). After several
readings spread across a few different days, switch to "Week" and confirm the chart shows
one point per day with saved data, colored to match each reading's level, and the breakdown
percentages add up sensibly. Toggle to "Month" and confirm it re-aggregates into weekly
buckets instead of re-querying (should feel instant, not a network/DB delay).
