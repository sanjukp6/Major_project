# Own-Recording Pipeline Test Report (O1)

**Date:** 2026-07-26
**Purpose:** Sanity/integration check -- does the pipeline (face-mesh -> CHROM rPPG -> HRV,
EAR/blink) run correctly on real phone-camera footage, outside the curated UBFC-Phys
dataset? This is **not** an accuracy validation: there is no contact-sensor (pulse
oximeter/ECG) ground truth for this recording, so no MAE/RMSE/correlation can be computed,
unlike the per-subject reports in `rppg_validation_report.md`.

## Recording specs

| | O1-T1 | O1-T2 |
|---|---|---|
| File | `O1-T!.mp4` | `O1-T2.mp4` |
| Resolution | 3840x2160 (4K) | 3840x2160 (4K) |
| Frame rate | 30.01 fps | 30.01 fps |
| Duration | 81.7 s | 82.0 s |
| Face detected | 100.0% of frames | 100.0% of frames |

Both well above the pipeline's minimum requirements (60s window, ~24-30fps for reliable
blink capture). 100% face detection across both clips is better than most UBFC-Phys
dataset subjects achieved.

## Recorded conditions (self-reported)

- **T1**: Sitting, relaxed, staring at the screen, no talking or deliberate movement.
- **T2**: Sitting, but with fast (muted) talking, deliberately exaggerated stressful facial
  expressions, eyes moving up, eyes closing repeatedly, looking slightly down, "angryish"
  expression -- i.e. **acted** stress, not a genuine stress-inducing task.

## Results (one 60s window per clip)

| Metric | O1-T1 | O1-T2 | Change |
|---|---|---|---|
| Estimated HR (CHROM) | 105.2 bpm | 112.0 bpm | +6.8 bpm |
| SDNN | 198.6 ms | 179.8 ms | -18.8 ms |
| RMSSD | 259.2 ms | 254.8 ms | -4.4 ms |
| pNN50 | 83.3% | 81.7% | -1.7 pts |
| LF/HF ratio | 0.126 | 0.187 | +0.061 |
| Blink rate | 6.0/min | 20.0/min | +14.0/min |
| EAR mean | 0.252 | 0.259 | +0.007 |
| Peaks detected (60s) | 104 | 111 | +7 |

Full per-window CSV: `outputs/reports/own_recording_test.csv`.

## Plausibility check

Both windows fall inside the wide sanity bands used by `08_test_own_recording.py`
(HR 45-160bpm, blink rate 5-40/min) -- no hard failures, pipeline completed cleanly with
no crashes or dropped frames on either file.

## Interpretation -- read with caution

**What this confirms (the actual point of this test):** the pipeline is not secretly
coupled to anything UBFC-Phys-specific (1024x1024 resolution, ~35fps, .avi container,
lab lighting). It ran end-to-end on ordinary 4K/30fps phone footage with perfect face
tracking. That was the real goal of this test, and it passed.

**What the T1 -> T2 numbers do *not* reliably show:** a genuine relaxed-vs-stressed
physiological contrast. Two confounds specific to how T2 was recorded make the result
hard to trust as a stress signal:

1. **Motion artifacts.** CHROM estimates pulse from subtle skin-color changes; deliberate
   head/mouth/eye movement (talking, exaggerated expressions) introduces its own
   brightness/color changes that the algorithm can mistake for pulse signal. The +6.8bpm
   rise in T2 is more likely explained by this than by a real heart-rate increase --
   this is the same failure mode documented for the flagged dataset subjects
   (s8/s9/s14 in `PLAN.md`), just self-induced here on purpose.
2. **Blink rate was directly controlled, not emergently detected.** You deliberately
   closed your eyes repeatedly as part of acting out stress, so the 6->20/min jump
   confirms blink *detection* works mechanically, but doesn't demonstrate the pipeline
   picking up on an involuntary behavioral cue.

This is exactly why UBFC-Phys (and the report's methodology) uses *genuine* stress
induction -- real public speaking, real timed arithmetic -- rather than acted
expressions: real autonomic responses look different from, and don't carry the same
motion confounds as, performed ones.

**On the absolute HR value (105bpm at "rest"):** on the high side for a resting heart
rate (typically 60-90bpm). Could be genuine (camera self-consciousness, prior activity,
individual baseline) or could reflect CHROM's known accuracy ceiling (the dataset
validation puts typical error around 5-10bpm MAE, occasionally worse) -- not
distinguishable without a real ground-truth reading for comparison.

## Recommendation

For a follow-up test that's actually informative about stress detection (not just "does
it run"), record a second T2 that induces **genuine** mild stress (e.g. real timed mental
arithmetic, or speaking aloud about something mildly uncomfortable) while staying
physically still and facially neutral, matching T1's stillness. That isolates the
physiological signal from the motion/acting confound and would let this test meaningfully
compare against T1.
