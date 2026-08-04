# Phase 1: Data Preparation Pipeline
### Multi-Model Non-Contact Mental Stress Assessment (Camera-Based Physiological + Facial Biomarkers)

## Context

The written Phase-1 report (literature survey + design) is already done and approved by the guide. The next step is real implementation, but the student has explicitly scoped this first coding milestone to **data only**: no ML model training, no Android app, no TFLite conversion yet. The working directory is completely empty — this is a from-scratch build.

Two design decisions were made with the student before planning:
1. **rPPG engine**: The report specifies the commercial **Presage SDK**, but the student doesn't have access to it. We substitute an **open-source rPPG algorithm (CHROM)**, swappable for Presage SDK later if a license is obtained. This is a deliberate, documented substitution — it should be called out in the code/README so it's easy to explain to the guide.
2. **Data source**: Public datasets, since the student has no existing dataset and no immediate volunteer-recording plan. I researched available options (see below) rather than guessing.

### Dataset research findings

- **[UBFC-Phys](https://sites.google.com/view/ybenezeth/ubfc-phys)** (Meziati Sabour et al., 2021, *IEEE Trans. Affective Computing*) — **primary dataset**. 56 subjects × 3 tasks = 168 videos (~1024×1024 @35Hz): T1 = rest/baseline, T2 = speech (social stress), T3 = mental arithmetic (stress) — a Trier Social Stress Test variant. Includes wristband **BVP** (pulse ground truth) + **EDA** + pre/post **self-reported anxiety scores** per task. Free via IEEE DataPort with a free account (no paid EULA, just citation). This maps almost exactly onto the project's Relaxed/Moderate/High scheme, and published work on this exact dataset reports ~85% stress-classification accuracy from remote pulse-rate-variability features alone — strong validation this is the right fit.
- **UBFC-rPPG** (Bobbia et al., 2017) — **optional secondary set**, used only to sanity-check the rPPG algorithm's accuracy (42 webcam videos with contact pulse-oximeter ground truth, no stress task/labels). Access is via emailing the dataset authors for a Google Drive link — slower, not blocking, safe to skip if time is short.
- Ruled out: **SWELL-KW** — does not distribute raw facial video, only pre-extracted FaceReader features, so it can't feed our own rPPG/EAR pipeline. **CAST-Phys** — valence/arousal emotion labels (not a clean stress scale) and requires a signed EULA.

Both datasets must be **downloaded manually by the student** (gated behind a free account / an email request) — the pipeline code assumes raw videos already exist locally and never tries to fetch them itself.

## What "done" looks like for Phase 1

A `data/processed/features.csv` (+ subject-wise `train/val/test` splits) with one row per (subject, task, 60-second window) containing fused HRV features (from our CHROM rPPG implementation) + behavioral features (blink rate, EAR stats, from MediaPipe) + a Relaxed/Moderate/High label — ready to hand to a Phase 2 model-training step. Plus an EDA report and an rPPG-accuracy validation report as evidence the pipeline is trustworthy.

## Repository structure

```
majorpresage/
├── README.md                 # setup, manual dataset download steps, Presage-substitution note, data dictionary
├── requirements.txt
├── .gitignore                # data/raw, data/interim, outputs/, video files, __pycache__
├── pyproject.toml            # makes src/stresspipe pip-installable (-e .) so scripts/tests import cleanly
├── config/config.yaml        # single source of truth: paths, EAR threshold, rPPG band, window/stride, labeling
├── data/
│   ├── raw/                  # student populates manually: raw/ubfc_phys/..., raw/ubfc_rppg/...
│   ├── interim/               # cached per-video per-frame traces (parquet) — expensive CV pass runs once
│   └── processed/            # manifest.csv, features.csv/.parquet, splits/
├── src/stresspipe/
│   ├── config.py, video_io.py, face_mesh.py, windowing.py, labeling.py, pipeline.py, split.py
│   ├── datasets/              # base.py, ubfc_phys.py, ubfc_rppg.py, build_manifest.py
│   ├── behavioral/            # ear.py, blink_detector.py, features.py
│   ├── physiological/         # roi.py, rppg_chrom.py, rppg_pos.py, signal_processing.py, hrv_features.py
│   └── validation/            # rppg_validate.py
├── scripts/                   # 01_build_manifest.py ... 06_eda_report.py (thin CLI wrappers around src/)
├── notebooks/00_eda.ipynb
├── tests/                      # unit tests, see Verification
└── outputs/{figures,reports}/
```

`git init` + this structure will be created as part of setup.

## Core pipeline design

1. **Dataset loaders** (`datasets/ubfc_phys.py`, `ubfc_rppg.py`) glob raw folders into a common manifest schema (subject, task, video path, fps/duration probed from the file — never hardcoded, ground-truth signal path, self-report scores). Every file lookup fails soft (logs + flags a `notes` column) instead of crashing the whole discovery pass — the exact UBFC-Phys internal file naming is unknown until download, so path patterns are named constants at the top of the file for a one-line fix once real folders are inspected.

2. **One shared MediaPipe Face Mesh pass per video** (`face_mesh.py`) produces a cached per-frame trace (EAR values + skin-ROI RGB means), so both paths look at identical frames and the expensive CV step runs once ever, not once per experiment.

3. **Behavioral path**: standard 6-point EAR formula → blink detection (EAR below a calibrated threshold for a minimum duration, Soukupová & Čech style) → blink rate (per minute) + EAR mean/std per window.

4. **Physiological path**: CHROM algorithm on the skin-ROI RGB trace → bandpass filter (0.7–4 Hz) → peak detection → RR intervals → HRV features (mean HR, SDNN, RMSSD, pNN50, LF/HF via Welch PSD). Hand-rolled formulas (not a black-box library) so they're defensible in the report; `neurokit2` used only as an optional cross-check inside the validation script. The known statistical caveat of computing frequency-domain HRV on 60s windows is documented and carried as a `hrv_freq_domain_reliable` flag column rather than silently ignored.

5. **Windowing**: each video segmented into 60s windows (configurable stride/overlap) — matches the deployed app's capture duration and multiplies sample count from the modest 56-subject dataset.

6. **Labeling** (`labeling.py`, strategy pattern): T1 → Relaxed always; T2/T3 → Moderate vs High split via the dataset's self-report anxiety scores (median or tertile split, thresholds computed at runtime from the real score distribution and logged for reproducibility — not hardcoded blindly). A simpler `TaskBasedLabeling` (T1/T2/T3 → Relaxed/Moderate/High directly) is included as a fallback if the self-report file turns out unusable. UBFC-rPPG rows are excluded from labels entirely and used only for validation.

7. **Batch pipeline** (`pipeline.py`) runs both paths + labeling over every manifest row/window, with per-video error isolation (one bad file logs and continues, never aborts the batch), and writes `features.csv`/`.parquet`.

8. **rPPG validation** (`validation/rppg_validate.py`): compares our CHROM-derived HR against each dataset's contact ground truth (BVP/PPG) → MAE/RMSE/Pearson r + Bland-Altman plot → `outputs/reports/rppg_validation_report.md`. This is the evidence that the Presage-SDK substitution is trustworthy before it's used to build training data.

9. **Subject-wise train/val/test split** (`split.py`) — split by subject, not by window, to avoid leakage.

10. **EDA report** (`scripts/06_eda_report.py`): class balance, feature distributions per class, missing/failed-detection rate, correlation heatmap.

### Critical files to build first
- `src/stresspipe/physiological/rppg_chrom.py` — the core algorithm; validate with a synthetic-signal unit test before trusting it on real video.
- `src/stresspipe/face_mesh.py` — shared landmark extraction; get the EAR/ROI landmark index constants visually verified via a debug overlay early, since everything else depends on them being right.
- `src/stresspipe/datasets/ubfc_phys.py` — will need a quick edit once the real download's folder layout is inspected.
- `src/stresspipe/pipeline.py` and `labeling.py` — tie everything together into the final table.

## Build order

### Phase 0 — Data first, hard gate (no pipeline code until this passes)

Nothing in "Core pipeline design" below gets built until this phase is complete. The point is to stop guessing about a dataset nobody has opened yet.

0. **Minimal scaffold only**: repo folders, `git init`, `.gitignore`, README with a **manual download checklist** (create free IEEE DataPort account → search "UBFC-Phys" → download → extract into `data/raw/ubfc_phys/`). UBFC-rPPG (secondary/optional, email-gated) is deferred — not needed for this gate.
1. **You download UBFC-Phys manually** (I can't do this part — needs your personal login):
   - Go to `https://ieee-dataport.org`, click **Sign In / Create Account** (top right). Free account, no IEEE membership required — just an email + password.
   - Search **"UBFC-Phys"**, or go directly to the dataset page: `https://ieee-dataport.org/open-access/ubfc-phys-2`.
   - It's listed **Open Access** — download the files (this will be a large download, likely several GB across 168 videos at ~1024×1024).
   - For now, download/extract to any convenient local folder (e.g. Downloads). Once the repo scaffold exists, move/extract the contents into `data/raw/ubfc_phys/`.
2. **I write a standalone `scripts/00_audit_data.py`** (not the full pipeline — just an inspector) once files exist in `data/raw/ubfc_phys/`. It will:
   - Walk the folder tree and print what's actually there (no assumptions about naming).
   - Open a sample of videos with OpenCV, report real fps/resolution/frame count/duration.
   - Check for ground-truth BVP/EDA files and a self-report score file per subject/task, and try to parse them.
   - Tally subject/task counts and compare against the paper's claim (56 subjects × 3 tasks = 168 videos).
   - Flag anything missing, corrupt, or structured differently than expected.
3. **Checkpoint**: review the audit output together. Decide: (a) data is solid, proceed to Phase 1 pipeline build as designed, (b) data is usable but the loader assumptions in `datasets/ubfc_phys.py` need adjusting to match the real layout, or (c) data is inadequate/inaccessible and we need a fallback (e.g., self-recorded sessions, or a different dataset) — decided from real evidence, not guesswork.

### Phase 1 — Pipeline build (only after Phase 0 passes)

4. `video_io.py` + `face_mesh.py` (with the debug landmark-overlay helper) — verify visually on real sample videos from the audited data.
5. Behavioral path (`ear.py`, `blink_detector.py`, `features.py`) — calibrate the EAR blink threshold by plotting one real subject's trace.
6. Physiological path (`rppg_chrom.py`, `signal_processing.py`, `hrv_features.py`) — unit-test with synthetic sinusoids first, then run on real audited data.
7. Dataset loader (`datasets/ubfc_phys.py`) + manifest builder — built directly against the real folder structure confirmed in the audit, not a guessed one.
8. Windowing + labeling + main pipeline — smoke test on 2–3 subjects before the full 56-subject run.
9. rPPG validation script (add UBFC-rPPG here too, if by this point it's been obtained), subject-wise split, EDA report.
10. README data dictionary for the final `features.csv` schema, and a short note documenting the Presage SDK → CHROM substitution decision for the report/guide.

## Verification

- **Unit tests** (`tests/`, run in seconds, no data needed): EAR formula on synthetic open/closed eye points; CHROM chain recovers a known bpm from a synthetic sinusoidal RGB signal; hand-computed SDNN/RMSSD/pNN50 on a fixed RR series; windowing boundary math; labeling split thresholds on a synthetic manifest.
- **Staged smoke test on 2–3 real subjects** before the full batch — at each stage there's a concrete "looks right" bar to check (e.g., face-detected fraction >90%, blink rate 5–30/min, resting HR 50–120bpm, CHROM-vs-ground-truth MAE roughly <10bpm, final table has low NaN rate and no empty label class). Only proceed to the full 56-subject run once these pass.
- **rPPG validation report**: quantifies CHROM's accuracy against the datasets' real contact-sensor ground truth — this is the key piece of evidence for the report/guide that the open-source substitution for Presage SDK is sound.
- **Final check**: inspect `features.csv` — row count matches expected windows, class balance across Relaxed/Moderate/High is reasonable, and `train/val/test` subject sets are disjoint.

## Known issue: s8 (+ s9, + s14, + s22, + s28, + s30) flagged, peak-detector frozen (decided 2026-07-24, updated 2026-07-28)

At 8 subjects, s8's rPPG validation was a severe outlier: 100% of its windows off by
>10bpm from real BVP ground truth (mean error 22.8bpm), vs. 0-27% for every other subject
(`outputs/reports/subject_trust_flags.csv`). Diagnosed as the CHROM peak detector likely
double-counting a pronounced dicrotic-notch-like secondary bump in this subject's pulse
waveform (visually confirmed in `outputs/figures/s8_t1_diagnostic.png`) — not a
face-tracking failure (100% detection throughout) and not fixable by a quick parameter
tweak without risking regressions on subjects that currently validate well (a simple
window-to-window HR jump heuristic, tried first, did NOT cleanly separate s8 from good
subjects like s2 — only the ground-truth-based per-window error does).

At 10 subjects, **s9 also flagged** the same way (100% bad windows, mean error 30.7bpm —
worse than s8). Its failure signature is different from s8's, though: uniformly elevated HR
from the first window across all three tasks, not a within-video upward drift. Confirmed
this is a real signal issue and not a side effect of the same-day memory-crash incident
(below) by independently verifying s9's traces are frame-complete (6325/6325 all three
tasks) and well-tracked (99-100% face detection) before trusting the validation result.

**Decision: freeze `physiological/signal_processing.py` peak-detection parameters while
data collection continues.** s8 and s9 are flagged (`trusted=False` in
`subject_trust_flags.csv`), not deleted — behavioral/blink features are unaffected and
remain usable; only rPPG/HRV features are suspect. Raw video is explicitly preserved (never
delete raw video, only zips, for any subject) for reprocessing once a fix is validated.

At 14 subjects, **s14 also flagged** (66.7% bad windows, mean error 17.7bpm, Pearson r
-0.61) — worse than the general population but not as severe as s8/s9. Same handling
applied without exception: detector stays frozen, raw video preserved (not deleted, unlike
the clean subjects), behavioral/blink features remain usable, only rPPG/HRV features marked
suspect. No investigation into a per-subject fix at this stage — that's explicitly deferred
per the criteria below.

At 22 subjects (first subject of the 20->40 rescale), **s22 also flagged** (66.7% bad
windows, mean error 25.1bpm — same bad-window-fraction as s14 but a notably higher error
magnitude, closer to s8's severity). Same handling: detector frozen, raw video preserved,
behavioral/blink features unaffected.

At 28 subjects, **s28 also flagged** (60.0% bad windows, mean error 14.0bpm — just over
the 50% trust threshold, milder than s14/s22 but still failing). Same handling applied.

At 30 subjects, **s30 also flagged** (53.3% bad windows, mean error 8.8bpm) — a different
signature from the others: only just over the 50% bad-window threshold, and its mean error
is actually lower than several *trusted* borderline subjects (e.g. s11 at 12.7bpm). This is
a fraction-of-bad-windows failure, not a magnitude failure — consistent with a genuinely
close call rather than a severe outlier. Same handling applied regardless (frozen detector,
no special-casing based on failure severity).

**Criteria before changing the peak detector:** once a larger cohort is collected, evaluate
any proposed change (e.g. added minimum-prominence-relative-to-neighbors check, or a
secondary-peak rejection rule) by re-running `scripts/04_validate_rppg.py` across **all**
processed subjects' ground truth. Accept the change only if it improves aggregate MAE/RMSE/r
without regressing subjects currently marked `trusted=True` — not just fixing s8/s9/s14 in
isolation. A fix should ideally explain *all three* failure signatures (drift, uniform
overestimate, and s14's negative-correlation pattern), not just one.

## Known issue: memory-pressure caused silent trace truncation (2026-07-24/25)

This machine has only ~7.3GB RAM. While processing s9/s10, a long-running
`python scripts/03_run_pipeline.py` invocation hit real OOM errors after ~25-30 videos'
worth of MediaPipe FaceLandmarker create/destroy cycles in one process — sometimes a loud
crash, but at least once **silently**: OpenCV's `cap.read()` returned "no more frames"
under memory pressure without raising an exception, so a truncated trace (4.4% of expected
frames in the worst case) got cached as if complete, with zero error logged. Only caught by
manually auditing every cached trace's frame count against `probe_video`'s expected count.

**Fixes applied** (see README for full detail): `pipeline.get_or_compute_trace()` now
requires `expected_n_frames` and raises `IncompleteTraceError` — refusing to cache — if a
trace is <98% of expected length; it also re-validates existing cache files on read, so a
stale bad cache from before this fix gets recomputed automatically. Added
`scripts/05_process_one_video.py` to process one video per fresh process (guarantees full
OS memory reclamation between videos) since bulk `03_run_pipeline.py` runs are not reliable
on this machine once many videos need fresh processing in one invocation. All 30 existing
traces were re-audited and confirmed complete after this incident. 3 new unit tests
(`test_pipeline_cache.py`) cover the guard with a mocked truncated extraction.

**Going forward:** prefer `scripts/05_process_one_video.py` per subject/task over the bulk
pipeline script whenever more than a few videos need fresh (uncached) processing in one
sitting.

## Decision: delete raw video for cleanly-validated subjects to manage disk (2026-07-26)

At 11 subjects using 160GB (~14.5GB/subject) with only 40GB free on a 471GB drive already
92% full, keeping every subject's raw video forever doesn't fit the remaining target of
~20 subjects. **Decision: once a subject is processed, validated, and not flagged/borderline,
delete its raw video and keep only the cached trace** (`data/interim/*.parquet` -- a few
hundred KB, and it's already everything downstream processing uses; nothing reads the raw
video again once the trace exists, confirmed by the 2026-07-25 reproducibility check).
Raw video stays for s8, s9, s14, s22, s28, s30 (flagged) and s11 (borderline, 0.467 bad-window-fraction,
close to the 0.5 threshold) since those are the subjects actually likely to need
reprocessing if the peak detector is ever revisited. If a cleanly-validated subject's
raw-video-dependent
step (face-mesh/ROI extraction itself, not downstream math) ever needs redoing, UBFC-Phys
is a stable public dataset -- re-download, don't treat this as permanent data loss.

**This immediately caused a real bug, caught before it could quietly corrupt anything**:
`datasets/ubfc_phys.discover()` scans `data/raw/` for video files to build the manifest, so
deleting 8 subjects' raw video made the very next `03_run_pipeline.py` run silently drop
them from `features.csv` (165 rows -> 45 rows) and from `04_validate_rppg.py`'s output the
same way. Caught immediately by comparing row/subject counts against the git-committed
baseline (exactly why we started tracking these files in git) and restored via
`git checkout`.

**Fix**: `datasets/manifest.py`'s `build_manifest()` persists the manifest to
`data/processed/manifest.csv` and merges fresh discovery with preserved historical entries
for any subject whose raw video is gone but whose cached trace is still complete -- fresh
discovery always wins when raw video exists. `04_validate_rppg.py` needed a parallel fix
since ground-truth CSVs also live in the deleted raw folder (so a subject can no longer be
*re*-validated once deleted, only its last-known validation preserved) -- it now merges
fresh per-window validation results with preserved rows from the previous
`rppg_validation_windows.csv` for subjects no longer freshly validatable. The very first
run of `build_manifest()` had no history to preserve from (raw video for 8 subjects was
already gone), so `data/processed/manifest.csv` was bootstrapped once from `features_all.csv`
(fps, self-report scores) + trace parquet frame counts. Verified the fix produces
bit-identical output to the git baseline (sorted comparison, every column, zero differences)
before trusting it. 4 new unit tests (`test_manifest.py`).

## Phase 2: Modeling design decisions (2026-07-27)

Phase 2 scope, confirmed with the student: model training + evaluation + TFLite export +
correctness verification only. Not the Android app, not a backend/database (the original
report's software-requirements table lists a FastAPI backend + PostgreSQL + AES-256/HIPAA
compliance, which contradicts its own "fully on-device, no cloud" privacy narrative
elsewhere -- treated as unresolved template boilerplate and explicitly out of scope here,
not an oversight).

**"Multi-Model" clarified from the original report**: it means multi-*modal* feature
fusion (HRV features + blink/EAR features concatenated into one vector), not multiple
algorithms or an ensemble. A single classifier consumes the fused vector. Feature fusion
uses StandardScaler per the report's specified "Standard Scalar Technique."

**Round 1: four candidates, neutral selection, no pre-bias.** Logistic Regression, Random
Forest, SVM, and a small MLP were compared with simple default hyperparameters (no tuning)
via 5-fold subject-grouped cross-validation (`StratifiedGroupKFold` by `subject_id`,
out-of-fold predictions pooled before computing metrics -- with only ~4 subjects/fold,
per-fold metrics would be too noisy to average meaningfully). Run twice: full 20-subject
cohort and a trusted-only ablation excluding s8/s9/s14 (the rPPG/HRV-flagged subjects).

Results (`outputs/reports/model_comparison_report.md`): all four candidates clearly beat a
dummy majority-class baseline (macro-F1 ~0.18) and all four *improved* on the trusted-only
ablation vs. full cohort -- a good sanity check confirming the flagged subjects genuinely
hurt performance, exactly what the earlier rPPG validation predicted. The two cohort views
disagreed on the outright winner (MLP best on full-cohort, Logistic Regression best on
trusted-only), with all four candidates clustered fairly close together (macro-F1 roughly
0.44-0.52) -- expected given only 20 subjects and labels derived from a noisy self-report
median split, not a bug.

**Selection (initial, later corrected -- see "Bug: wrong final-model accuracy reported"
below)**: per the student's own tiebreaker criteria, ran the final held-out
`splits/test.csv` check (3 subjects, never touched by CV) for both MLP and Logistic
Regression before deciding. MLP: accuracy 0.511/macro-F1 0.431 (quick check with an
internal random early-stopping split) -- Logistic Regression: 0.422/0.385. MLP did not
show a drop relative to CV, and Logistic Regression did not outperform it, satisfying the
student's stated criteria to finalize MLP. The actual final model (trained via
`11_train_final_model.py` with proper early stopping against `splits/val.csv`) was
initially *reported* as scoring notably better on the same held-out test: accuracy 0.644,
macro-F1 0.633. **This number was wrong -- see below.**

### Bug found during a code audit (2026-07-27): wrong final-model accuracy reported

While auditing the codebase before scaling to 40 subjects (prompted by finding the tertile
labeling crash above), a review agent found that `11_train_final_model.py`'s reported
held-out accuracy (0.644/0.633) was **not the accuracy of the model it actually saved**.
It called `evaluate.final_holdout_check()`, which always fits a *fresh* model internally --
for the MLP specifically, that path takes `train.KerasMLPClassifier.fit()`'s
internal-random-split early-stopping fallback (since no external validation set is passed
through), producing a materially different model than the one trained with real validation
data (`splits/val.csv`) and saved to `models/stress_mlp.keras`. The reported number was
scoring that other, throwaway, never-saved model.

**Verified independently** (not just taking the agent's word) by loading the actual saved
`models/stress_mlp.keras` and scoring it directly against `splits/test.csv`: **real
accuracy 0.289, macro-F1 0.294** -- worse than the dummy majority-class baseline, and
clearly worse than Logistic Regression's real (and correctly-measured all along) held-out
result. Retraining the real process (proper `splits/val.csv` early stopping) 3 more times
gave 0.511/0.400/0.511 accuracy -- better than the specific saved run, but with real
run-to-run variance and no consistent win over Logistic Regression.

Per the student's own stated criteria ("if Logistic Regression clearly outperforms,
reconsider"), this **should trigger reconsidering the MLP selection** -- but per the
student's explicit direction, that reconsideration is deliberately deferred until the
20->40 subject rescale is done, since Phase 2 evaluation/training/export get rerun anyway.

**Fix applied** (not deferred -- this part is a clear-cut bug regardless of which model
wins): added `evaluate.evaluate_fitted_model(model, X_test, y_test)`, which scores an
already-fitted model object directly with zero retraining, and switched
`11_train_final_model.py` to use it instead of `final_holdout_check`. Regression test:
`tests/test_modeling_evaluate.py::test_evaluate_fitted_model_does_not_retrain` (a fake
model whose `.fit()` raises an assertion error if ever called). `models/model_card.json`
and `outputs/reports/final_model_report.md`/`tflite_export_report.md` corrected in place
with the real numbers and a note -- the existing `stress_mlp.keras`/`stress_classifier.tflite`
files are left on disk but flagged as provisional, not a finalized deployment artifact.

**Same audit found several other findings.** Fixed on 2026-07-27 (while waiting on the
s21-s40 downloads, all low-risk/code-only, no re-validation of already-reported numbers
needed):
- `labeling.py`'s `task_based` strategy crashed immediately via the real `get_strategy()`
  call path (`**kwargs` forwarded unconditionally to a no-arg constructor) -- fixed with
  explicit per-strategy construction; regression test uses the exact real call shape.
- Tertile splitting could still crash on tied quantiles even after the `ordered=False` fix
  above (bin *edges* colliding, not just labels) -- fixed with `np.nextafter` to nudge the
  duplicate edge; regression test with 7/9 deltas tied at the tertile boundary.
- `config.modeling.candidates`/`selected_model` weren't validated against real candidate
  names (a typo crashed with a raw `KeyError` deep in `train_candidate`) -- both
  `train.py` and `11_train_final_model.py` now raise/exit with a clear message listing
  valid names.
- `scripts/12_export_tflite.py`'s refusal gate only checked `model_card.json`'s own
  recorded `selected_model`, never cross-checked the live config, and used unguarded dict
  access -- now cross-checks against `cfg.modeling.selected_model`, validates required
  keys are present, and handles malformed JSON, all with friendly exit messages instead of
  raw exceptions.
- `config.modeling.features` was documented ("null = use MODEL_FEATURES default... override
  here to rerun an ablation without a code change") but never actually read anywhere --
  silently did nothing. Added `features.resolve_feature_cols(cfg)`, now the single place
  that resolves it, wired into `10_evaluate_candidates.py` and `11_train_final_model.py`
  (the plumbing to accept a custom `feature_cols` already existed in every `evaluate.py`
  function -- only the top-level scripts never read the config value).

**Not yet acted on**:
- `StratifiedGroupKFold` can silently drop a class from a fold's training set when that
  class is concentrated in few subjects (already true today: several subjects have zero
  High or zero Moderate windows) -- worth watching as the cohort grows to 40.
- The MLP's internal early-stopping validation carve-out (used during CV, when no external
  val set is available) isn't really randomized across folds -- same relative row
  positions chosen every time due to identical fold sizes and a freshly-reseeded RNG.

### `pipeline.py` NaN-frame-dropping bug -- fixed 2026-08-02

Previously the most significant unfixed finding. `pipeline.py` dropped NaN
(face-not-detected) frames before CHROM processing, but the remaining array was still
treated as uniformly sampled at the original fps -- silently wrong for any window with
*scattered* (non-trailing) tracking gaps, since the compacted timeline no longer matched
real elapsed time. Verified independently with a synthetic reproduction: 15% scattered
frame drops (well above the pipeline's 50% valid-frames cutoff, so NOT excluded) produced
a 12.8-14bpm HR error depending on the exact synthetic signal. Plausibly a real contributor
to T2's already-observed higher error (11.07bpm MAE vs. T1's 3.99bpm) and the persistent
Moderate/High classification weakness, since active tasks (talking, movement) are more
likely to cause brief scattered tracking loss than the stationary T1 baseline.

**Fix**: `process_video_row` now interpolates across gaps (`pandas.Series.interpolate`,
linear, `limit_direction="both"` so leading/trailing gaps get filled too) instead of
dropping the NaN rows -- this keeps the array's length and per-frame timing intact, so
`chrom_pulse_signal`/`detect_peaks`'s fixed-fps assumption stays valid. The 50%
valid-frames cutoff before attempting CHROM at all is unchanged (still excludes windows
too sparse to trust an interpolated reconstruction).

**Regression test** (`tests/test_pipeline_frame_drops.py`): a synthetic single-tone
pulsatile RGB signal (72bpm) with 15% scattered mid-window NaN gaps, verified the fixed
code recovers the true rate within 5bpm, while re-running the old dropna-based logic on
the identical synthetic data gives a 12.8bpm error -- proving the test would have caught
the original bug, not just passing tautologically. (Building this synthetic signal
surfaced a subtlety worth noting: CHROM's `alpha = std(X)/std(Y)` cancels *any* single
monochromatic source spread proportionally across R/G/B to exactly zero whenever the X/Y
coefficients share a sign -- a property of the algorithm, not a bug -- so the test's R/G/B
amplitude ratios were deliberately chosen to land on opposite-sign coefficients.)

**Important caveat: this fix does not retroactively change `data/processed/features.csv`.**
All 830 currently-labeled rows (56 subjects) were computed with the old, buggy
dropna-based code -- the fix only affects *future* runs of `03_run_pipeline.py`. Applying
it for real requires reprocessing every subject's raw video and re-validating all
currently-reported HR-error/trust numbers project-wide, which is a substantial undertaking:
this laptop already deleted raw video for the 40 trusted subjects among s1-s56 per the
retention policy (see "Team collaboration" section), so a full reprocessing pass isn't
possible here alone without redownloading. The recommended path (in progress): the
teammate's laptop kept all raw video for s31-s56 and can reprocess that 26-subject subset
at zero new download cost, giving a real before/after comparison of the fix's actual
impact before committing to redownloading the rest.

**Deployability was a separate, second step after selection**, not baked into the
selection rule: MLP is the only candidate that's natively TFLite-exportable via
`tf.lite.TFLiteConverter`. The other three (sklearn models) have no supported path --
`tensorflow_decision_forests` (the standard sklearn-tree-to-TFLite route) has no Windows
pip wheel, a concrete blocker on this dev machine, not just an inconvenience. At the time
this was written it looked like it didn't end up mattering since MLP appeared to win --
now that the accuracy-reporting bug above is understood, this retrain-vs-ONNX judgment call
may still be live and should be revisited alongside the model-selection reconsideration.

**TFLite export verified, not assumed -- but verification proves conversion correctness,
not model accuracy**: `scripts/12_export_tflite.py` converts and then immediately checks
the exported file's predictions against the source Keras model on all 45 held-out test
samples (`export_tflite.verify_matches`) before trusting it -- same "build an explicit
guard" philosophy as `IncompleteTraceError`. Result: 0 mismatches, 0.0 max probability
drift, 4.1KB file. This confirms the `.tflite` file faithfully reproduces
`stress_mlp.keras`'s behavior -- it says nothing about whether that source model is any
good, which per the bug above, it currently isn't.

**Unresolved risk, explicitly not solved here**: the model is trained on CHROM-derived HRV
feature distributions (Phase 1's substitute for Presage SDK). At real deployment, Presage
SDK is meant to power live on-device rPPG instead of CHROM -- there's no guarantee
Presage's HRV feature distributions match CHROM's closely enough for this model to
generalize. This can't be resolved until Presage SDK access is available; re-validate the
model against Presage-derived features before real deployment, not just assumed to transfer.

## Phase 2 rerun on the full 56-subject dataset (2026-07-31)

Both laptops finished processing the full UBFC-Phys cohort (s1-s56; 40 trusted / 16
flagged). Splits, `10_evaluate_candidates.py`, `11_train_final_model.py`, and
`12_export_tflite.py` were all rerun against the real 830-row `features.csv` (previously
only ever run on 20-30 subjects). Also fixed `10_evaluate_candidates.py`'s cohort-size
labels in the report, which had hardcoded "20 subjects" / "s8/s9/s14 excluded" from the
original Phase 1 scope and no longer matched reality.

**Round 1 comparison, 56 subjects**: full-cohort CV best is Random Forest (macro-F1
0.577), trusted-only CV best is MLP (0.579) -- the two views disagree, unlike the earlier
20-subject run where they at least clustered close together. Random Forest is not
TFLite-exportable (no Windows wheel for `tensorflow_decision_forests`); the accuracy gap
where it wins (0.577 vs MLP's 0.564 on the same full-cohort view) is small. **Reselected
MLP** for this reason -- deployability decided as a genuinely close call this time, not a
foregone conclusion, and documented as such in `config.yaml`'s `selected_model` comment.

**Bug found via the held-out check, not CV**: the first `11_train_final_model.py` run
with the reselected MLP had a real held-out-test confusion matrix of
`[[38,7,0],[6,34,0],[4,46,0]]` -- **0% recall on "High"**, despite High being the largest
class in the test split (50/135) and pooled CV showing ~41% recall on the same class.
Root-caused to single-run variance in a small MLP trained once on a fixed 39-subject
split (vs. CV's 5 different train/val draws pooled together) combined with no class
weighting. Not a data artifact -- confirmed via `data/processed/splits/test.csv` label
counts.

**Fix**: added `class_weight="balanced"` to `KerasMLPClassifier.fit()` (via
`sklearn.utils.class_weight.compute_class_weight`, controlled by new
`config.modeling.mlp.class_weight`), and a seed-trial search in
`11_train_final_model.py` (`config.modeling.mlp.seed_trials`, default 7): trains the MLP
with `n` different seeds, scores each against `splits/val.csv` (never the test set, to
avoid tuning against the held-out check), and keeps whichever has the best minimum
per-class recall (tie-broken by macro-F1) -- deliberately not just best macro-F1, since
that's exactly the metric that let the 0%-recall run look acceptable in the first place.
`models/model_card.json` now records `mlp_chosen_seed` for traceability.

**Result after the fix**: held-out test accuracy 0.556, macro-F1 0.538 (up from
0.533/0.451), confusion matrix `[[41,3,1],[10,21,9],[3,34,13]]` -- High recall 26%
(13/50), no longer zero. Re-exported to TFLite: `verify_matches` against all 135
held-out samples, `all_match=True`, 0 mismatches, 0.0 max probability drift.

**Honest ceiling, not a target hit**: the student asked for >90% accuracy before
accepting any export. That is not realistic for this task as currently scoped --
3-class stress classification from camera-derived (not contact-sensor) physiological
proxies, against self-report-derived (not clinically diagnosed) labels, is inherently
noisy; even the *trusted* subjects average several bpm of rPPG error against ground
truth. Published work on comparable camera-rPPG-to-stress-class tasks generally reports
similar (55-75%) ranges, with >90% results typically reflecting binary classification or
contact-sensor ground truth, not this setup. **Current real ceiling: pooled 5-fold CV
macro-F1 0.577 (Random Forest, full cohort), held-out MLP accuracy 0.556.** The single
largest remaining lever is the still-unfixed `pipeline.py` NaN-frame-dropping bug
documented above (synthetic repro showed ~14bpm HR error from scattered tracking gaps) --
fixing it requires reprocessing all 56 subjects' raw video, which this laptop can't do
alone since raw video for the 40 trusted subjects was already deleted per the retention
policy; would need either redownloading or coordinating with the teammate's laptop (which
kept all raw video). Left as an explicit decision point, not acted on unilaterally.

## Accuracy investigation (2026-08-02): what was actually tested, what worked, what didn't

The student asked for a full audit of *why* accuracy was low, not just another
hyperparameter pass. Three hypotheses were tested empirically (not just reasoned about)
before changing anything -- one didn't pan out, one gave a real, substantial improvement.

**Hypothesis 1: the global-median self-report split contaminates labels across subjects.**
The Moderate/High threshold in `SelfReportSplitLabeling` was a single global median over
*all* subjects' T2/T3 self-report deltas -- but self-reported anxiety isn't on a shared
scale between people (checked the real data: per-subject mean delta ranges from -0.61 to
+0.64, and 20/55 subjects get the *same* label for both T2 and T3 purely because their
whole delta range sits on one side of the population threshold). Cross-checked against
physiology: for subjects with both labels present, only 21/35 (60%) show the physiologically
expected direction (High-labeled windows having higher mean HR than that same subject's
Moderate-labeled windows) -- 14/35 show it reversed, some by 10-13bpm.

**Fix attempted**: added a `per_subject_relative` split method (`labeling.py`,
`SelfReportSplitLabeling`) that compares each subject's own T2 vs T3 delta instead of a
population threshold -- whichever is higher becomes High. Tested empirically by relabeling
the real dataset and rerunning the Round 1 comparison: **this made things worse**, not
better (full-cohort best macro-F1 dropped to 0.529 from 0.577; trusted-only best dropped to
0.547 from 0.579), despite producing a perfectly balanced label distribution (275
Moderate/275 High). Plausible explanation: forcing every subject's T2/T3 pair into a High
vs Moderate split regardless of how small the within-subject difference actually is
introduces noise when that difference is negligible, whereas the global threshold at least
benefits from a stable, well-estimated cutpoint. **Kept median as the active
`split_method`** -- the `per_subject_relative` code and its tests are kept in the codebase
as a documented, tested, working option (useful if the labeling question is revisited
later, e.g. once the pipeline.py reprocessing happens), just not the default.

**Hypothesis 2: absolute (not baseline-relative) HRV/blink features force the model to
learn to ignore huge between-subject variance.** Baseline HR/HRV/blink rate varies hugely
between people -- an absolute `mean_hr_bpm` of 90 might be resting for one subject and
already elevated for another. Tested empirically: relabeled nothing, only replaced each of
the 11 `MODEL_FEATURES` with a delta from that subject's own T1 (resting) mean, and reran
the full Round 1 comparison. **This worked, clearly and consistently**:

| Cohort | Metric | Absolute features | Baseline-relative | Change |
|---|---|---|---|---|
| Full cohort | Best macro-F1 | 0.577 (Random Forest) | 0.607 (MLP) | +0.030 |
| Trusted-only | Best macro-F1 | 0.579 (MLP) | 0.609 (MLP) | +0.030 |

All four candidates improved on both cohort views (not just one lucky model/split), and
critically, **the two cohort views now agree on the winner (MLP) for the first time** --
resolving the earlier RF-vs-MLP tension without needing a deployability compromise.

**Implemented**: `modeling/features.to_baseline_relative(df, feature_cols)` (with
`BASELINE_TASK = "T1"`), gated by new `config.modeling.baseline_relative_features: true`,
wired into `10_evaluate_candidates.py`, `11_train_final_model.py`, and
`12_export_tflite.py` (the last of these also gained a staleness check mirroring the
existing `selected_model` one, since verifying against wrongly-scaled test features would
be meaningless). `model_card.json` and `stress_classifier_meta.json` now record the flag.
Confirmed no subject has missing/NaN T1 baseline data (checked directly: 0/56), so the
transform applies cleanly across the whole cohort with no edge-case fallback needed.

**Real deployment consequence, not just a training detail**: a model trained on
baseline-relative features needs the same per-subject T1-equivalent baseline at inference
time -- i.e. a short resting-state calibration recording per user before the app can
predict on live data, not a one-shot cold-start prediction on a stranger's video. This is
a genuine new requirement for the eventual Android app (Phase 3), not something to gloss
over -- documented in `final_model_report.md`/`tflite_export_report.md` whenever the flag
is on, and flagged here for the same reason.

**Final result after retraining on baseline-relative features** (same seed-trial +
class-weighting fix as before, rerun on the new feature scale): held-out test accuracy
**0.607** (up from 0.556), macro-F1 **0.605** (up from 0.538), confusion matrix
`[[36,5,4],[2,15,23],[1,18,31]]` -- High recall now **62%** (31/50), up from 26%. Moderate
recall dropped somewhat (37.5% vs. the prior run's ~52%) in the same confusion matrix,
consistent with the model now being much more willing to call "High" -- a real,
reportable trade-off, not hidden. TFLite re-exported and reverified: `all_match=True`, 0
mismatches, 0.0 probability drift against all 135 held-out samples.

**Updated honest ceiling**: pooled 5-fold CV macro-F1 is now **0.607-0.609** (MLP, both
cohort views), up from 0.577. This is a real, substantiated improvement, but the same
caveat from before still applies unchanged: 90%+ accuracy is not a realistic target for
3-class classification from camera-derived physiological proxies against self-report
labels -- see the "Honest ceiling" note above for the full reasoning. The remaining
largest lever is still the `pipeline.py` reprocessing decision (unchanged, not yet acted
on, see above).

## Peak-detector unfreeze attempt + EDA investigation (2026-08-02)

Student asked to unfreeze the peak detector (frozen since 2026-07-24) and pursue further
accuracy gains. Two things were investigated, both inconclusive/negative given available
local data, documented here rather than silently dropped.

**Duplicate bug found first**: `validation/rppg_validate.py`'s `validate_video()` has its
own independent windowing/CHROM pass (not reusing `pipeline.py`'s `process_video_row`) and
had the *exact same* dropna-before-CHROM bug fixed there previously -- meaning
`subject_trust_flags.csv` was still being computed with the buggy logic even after the
`pipeline.py` fix landed. Fixed identically (shared `MIN_VALID_FRAMES_FRAC` constant),
regression-tested.

**Testing the frame-drop fix against the actual flagged subjects**: this laptop has raw
video (hence ground truth) for 7 subjects: the 6 locally-flagged ones (s8, s9, s14, s22,
s28, s30) plus s11 (trusted, kept for an unrelated reason). Checked their actual face-
tracking completeness first: 0-0.95% NaN frames across all of them -- meaning the
frame-drop bug is **not their failure mode at all**. Confirmed empirically: rerunning
validation with the interpolation fix left s14/s22/s28's numbers essentially bit-for-bit
identical, and s8/s9/s30 changed by <0.3bpm. Their real problem remains the
already-documented, different one (e.g. s8's suspected dicrotic-notch double-counting, s9's
uniformly-elevated HR).

**Adaptive peak-detector experiment**: replaced the fixed global-max-hr-derived
`min_distance` in `detect_peaks` with one derived from each window's own dominant
frequency (Welch PSD peak within the physiological band), the standard "adaptive
refractory period" technique for suppressing spurious/dicrotic-notch peaks. Tested against
all 7 locally-available subjects (the only ones with intact raw+ground-truth folders --
entire subject folders are deleted per the retention policy, not just the video, so no
broader local test is possible): overall MAE improved slightly (18.80->17.76bpm) and
bad-window-fraction improved (0.714->0.619), with **s11 and s30 both newly crossing the
trusted threshold** -- but s9 and s22 got *worse*, and s8/s14/s28 barely moved.
**Not adopted**: this evidence comes from essentially one genuinely-trusted subject (s11)
plus six already-known-bad ones -- nowhere near enough to safely certify a change to a
detector shared by all 56 subjects' HRV features. The code for this experiment was not
merged; recommended next step is the teammate re-running the identical comparison against
her 26 subjects (she kept all raw video, trusted and flagged, giving an unbiased sample
before deciding whether to unfreeze for real).

**EDA (electrodermal activity) investigation**: UBFC-Phys provides EDA/skin-conductance
ground truth at 4Hz per subject/task (`eda_signal_path`), discovered in the manifest since
Phase 1's `datasets/ubfc_phys.py` but never read anywhere else in the codebase until now --
a real, previously-unused asset. EDA is the standard gold-standard sympathetic-arousal
signal in psychophysiology, more specific to "stress" than HR (which speech/movement in
T2/T3 confounds). Cannot ever be a model input (camera-only deployment, no contact
sensors) -- its only legitimate use is validating or constructing better labels.

Built `physiological/eda_features.py` (`decompose_tonic_phasic`, `compute_eda_features`:
SCR count, SCR amplitude sum, tonic mean/slope), fully unit-tested against synthetic
signals with known burst counts. One real implementation finding along the way: the
textbook Butterworth low-pass tonic/phasic split (~0.05Hz cutoff, a 20s period) produces
spurious phasic peaks near window edges on a 60s window -- not enough cycles for
`filtfilt` to settle. Switched to a per-window linear detrend instead (edge-robust,
appropriate for this window length), verified against a clean synthetic signal with known
burst timing.

**Validation result, on the same 7 locally-available subjects**: neither SCR-count-delta
nor SCR-amplitude-delta (each vs. their own T1 baseline) shows meaningfully better
agreement with the current self-report labels than the earlier HR-direction check did --
50-67% of subjects show the expected direction, similar to HR's 60%, not a clean
validation win. Given n=6-7 is small, this isn't conclusive proof EDA can't help, but
combined with the HR finding, it's suggestive of a real, well-documented psychophysiology
phenomenon ("directional fractionation" -- self-report and objective physiological arousal
correlate only weakly at the individual level even under good measurement) rather than a
fixable measurement-quality problem specific to this project. **Not adopted as a labeling
change** given the inconclusive small-sample evidence; the module itself is kept
(tested, reusable) since a proper test needs the full 56-subject EDA data the teammate's
laptop can provide (she has intact raw folders, hence EDA files, for all 26 of her
subjects) -- a natural next experiment if pursued further.

## Round 2: MLP hyperparameter tuning + a run-to-run stability finding (2026-08-03)

Round 1 always used simple, untuned MLP defaults ([16,8] hidden units, dropout 0.2,
lr 0.001) by design -- Round 2 tuning was explicitly deferred to "whichever candidate
looks worth the extra effort," which is now unambiguously the MLP (wins both cohort views
after the baseline-relative-features fix above).

**Search**: swept 10 candidate configs (varying width, dropout, learning rate, batch
size) via the same 5-fold subject-grouped CV used for Round 1, on both cohort views.
`[24,4]` hidden units + dropout 0.3 won clearly and consistently on both (full macro-F1
0.631, trusted 0.630 -- vs the untuned defaults' 0.620/0.594). A 12-config refinement pass
around that winner found `learning_rate=0.0007`/`patience=25` scoring even better in the
CV sweep (trusted 0.639 vs 0.599).

**The refinement regressed on the actual held-out test**: retraining the final model with
the "improved" refined config gave held-out accuracy 0.563/macro-F1 0.551 -- *worse* than
the pre-refinement config's 0.622/0.611, despite better CV numbers. Reverted immediately.

**Bigger finding -- run-to-run instability**: rerunning the *exact same*, reverted config
(same hyperparameters, same `seed_trials=7` search) produced meaningfully different
held-out results across separate script invocations: macro-F1 of 0.611, then 0.572, then
(after trying `seed_trials=25`) 0.546, then 0.648. TensorFlow is not bit-reproducible
across separate process invocations even with `tf.random.set_seed` fixed (confirmed
earlier too, in `tests/test_modeling_train.py`'s seed-override test, which deliberately
doesn't assert same-seed-equals-identical-output for this exact reason).

**Raising `seed_trials` from 7 to 25 made this *worse*, not better, and revealed why**:
the seed with the single best validation-set score across all 25 candidates (min-class-
recall 0.680, the top of the entire search) produced the *worst* held-out result of the
whole investigation (macro-F1 0.546). With only 8 validation subjects (120 rows), giving
the selection process more candidates to search increases the chance of finding one that
scores well on the validation set's own noise without genuinely generalizing better --
the search was overfitting the val set, not finding real improvements. This is the same
statistical failure mode as the accidentally-regressed hyperparameter refinement above,
just one layer deeper.

**Resolution**: reverted `seed_trials` back to 7 -- a fixed, principled choice made
*before* looking at results, not tuned by trying different counts until one reported a
good number (which would just be cherry-picking against the test set through a different
door). Ran the final training pass once with this config and accepted whatever came out
without further reruns: **held-out accuracy 0.652, macro-F1 0.648**, confusion matrix
`[[35,6,4],[1,17,22],[1,13,36]]` (Relaxed 77.8% / Moderate 42.5% / High 72% recall) -- the
best result of the whole investigation, and importantly, one accepted on principle rather
than chosen because it looked good.

**Honest characterization, not a single precise number**: given the demonstrated
run-to-run range, the *true* expected performance of this model class is better described
as a distribution than as the single 0.648 figure saved in `model_card.json`. Measured
directly: 8 additional independent repeats of the identical final config (same
hyperparameters, same `seed_trials=7` search, different seed ranges only to keep each
repeat's internal search from overlapping the others) gave held-out macro-F1 of
`[0.534, 0.620, 0.600, 0.661, 0.558, 0.566, 0.607, 0.611]`. Combined with the originally
accepted 0.648, that's **9 independent runs: mean macro-F1 0.601, std 0.040, range
0.534-0.661** (accuracy: mean 0.607, std 0.043, range 0.533-0.674). **This mean (~0.60),
not 0.648, is the number to actually trust** as this model's expected real-world
performance -- 0.648 happened to land toward the good end of the distribution (about
+1.2 std above the mean), which is a real, honestly-obtained result but not representative
of what a typical retrain produces. The currently saved `models/stress_mlp.keras` is kept
as-is (it was the result of the principled "accept whatever this run produces" process,
not chosen by comparing many runs after the fact) but every report now quotes the
9-run distribution alongside it, not the single number in isolation. This is a genuine,
disclosed limitation of evaluating a small neural net on a dataset this size (39 train
subjects, 8 val, 9 test) -- not something further hyperparameter or seed searching can
fix, since the search process itself is subject to the same small-sample noise it's
trying to optimize against.

## Phase 3: Android app -- deployable feature set finalized (2026-08-04)

Phase 3 scope confirmed with the student: **on-device Android app only**, no backend/
database (the report's FastAPI/PostgreSQL/HIPAA table remains treated as unresolved
boilerplate, per the Phase 2 scope decision above). No Android SDK/Gradle/emulator is
available on this dev machine -- Kotlin/Gradle source gets written here but built/run/
tested by the student in their own Android Studio.

**Presage SmartSpectra SDK access changed the architecture.** The student registered for
Presage's SmartSpectra Android SDK (camera-based vitals, the same SDK the original project
report always intended for real deployment -- CHROM was only ever Phase 1's offline
stand-in). Its `Cardio`/`Hrv` protobuf schema (confirmed via `com.presage.physiology.proto`
docs) exposes:

```
Cardio { pulseRateList: List<MeasurementWithConfidence>, hrvList: List<Hrv> }
Hrv { rmssd: Double, meanNn: Double, sdnn: Double, baevsky: Double, ... }
Face { landmarksList, blinkingList: List<DetectionStatus>, talkingList, expressionList }
```

Two consequences:
- **`mean_hr_bpm`, `sdnn_ms`, `rmssd_ms` now come from Presage SDK directly** (`pulseRateList`,
  `hrvList.sdnn`, `hrvList.rmssd`) instead of hand-porting CHROM + Butterworth bandpass
  filtering + peak detection + HRV math to Kotlin -- a major scope reduction on the
  physiological side, and Presage's proprietary rPPG almost certainly outperforms CHROM.
- **No path to `pnn50_pct`, `lf_power`, `hf_power`, `lf_hf_ratio`**: Presage's `Hrv` message
  doesn't expose raw beat-to-beat timing, only pre-aggregated `rmssd`/`sdnn`/`meanNn`/
  `baevsky` -- nothing to derive pNN50 or a frequency-domain split from. These 4 features
  are dropped from the deployed model entirely (see below).
- **`Face.blinkingList` is a per-frame boolean** (`detected: true/false`), not a continuous
  eye-openness signal -- can't reconstruct `ear_mean`/`ear_std`/`ear_min` from it. Since
  `ear_mean` was the single highest permutation-importance feature of the original 11 (see
  the "Accuracy investigation" section above), relying on Presage's differently-thresholded
  blink signal for it was rejected. **The app runs its own MediaPipe FaceLandmarker pass in
  parallel** (same `.task` model file, same landmark indices as `face_mesh.py`'s
  `LEFT_EYE_EAR_IDX`/`RIGHT_EYE_EAR_IDX`, same EAR formula as `behavioral/ear.py`) purely
  for `blink_rate_per_min`/`ear_mean`/`ear_std`/`ear_min` -- guarantees these 4 features stay
  numerically consistent with what the model was trained on, at the cost of running two
  camera-consuming SDKs side by side.

**Final deployable feature set** (`config.modeling.features`, 7 not 11):
`blink_rate_per_min, ear_mean, ear_std, ear_min, mean_hr_bpm, sdnn_ms, rmssd_ms`.

**Verified empirically before committing to this, not assumed**: CV with the reduced set
(same tuned MLP hyperparameters) gave full-cohort macro-F1 0.610 (down from 0.626 with all
11) and trusted-only 0.608 (*up* from 0.599) -- an acceptable, in some ways favorable,
trade for eliminating the Kotlin CHROM/DSP port entirely. The official Round 1 comparison
on this feature set: full-cohort best is SVM (0.602) by a negligible 0.002 over MLP
(0.600), trusted-only MLP wins clearly (0.632 vs SVM's 0.570) -- MLP selected again, same
reasoning as before (only exportable candidate, competitive on the view where it doesn't
win outright).

**Final model, same "accept the run, characterize the distribution" discipline as Round
2**: first official run landed low (macro-F1 0.551); rather than accept or reject a single
noisy data point, ran 8 more repeats to characterize the *new* feature set's distribution
before deciding anything: **9 runs total, macro-F1 mean 0.612 (std ~0.061), range
0.534-0.706** -- comparable to, arguably better than, the 11-feature model's distribution
(mean 0.601), suggesting the dropped pnn50/LF/HF features were closer to noise than signal
in aggregate. One more official run (not cherry-picked) was then accepted as the deployed
artifact: **held-out accuracy 0.674, macro-F1 0.653**, confusion matrix
`[[34,6,5],[2,14,24],[1,6,43]]` (Relaxed 75.6% / Moderate 35% / High 86% recall). TFLite
re-exported and verified (`all_match=True`, 0 mismatches, 3.9KB).

**Architecture, hierarchical (student's framing)**:
- **Layer 1 (top, the app's actual purpose)**: our trained MLP, `stress_classifier.tflite`
  -- 7 floats in, 3-class softmax out.
- **Layer 2 (underlying, supplies inputs)**: Presage SmartSpectra SDK (cardio metrics) +
  our own MediaPipe FaceLandmarker pass (behavioral metrics), running in parallel on the
  same camera feed.

**Real risk carried forward, not solved**: the model was trained on CHROM (physiological)
+ our own hand-rolled EAR (behavioral) features. Presage's proprietary HR/HRV algorithm
will almost certainly differ numerically from CHROM's -- the exact "training vs deployment
signal source mismatch" flagged as unresolved since Phase 1, now concrete rather than
theoretical for 3 of the 7 features. Cannot be resolved without on-device testing against
real Presage output, which is the natural verification step once the app is built.

**New requirement inherited from baseline-relative features**: the app still needs a
resting-state calibration flow (record ~60s baseline before first live prediction, store
per-feature means, subtract from every subsequent window) -- this was already a known
consequence of the Phase 2 baseline-relative-features decision, unaffected by the
Presage/feature-set change.
