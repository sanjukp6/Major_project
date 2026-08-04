# Multi-Model Non-Contact Mental Stress Assessment

Camera-based physiological (rPPG/HRV) + behavioral (blink rate/EAR) stress classification.
This repo covers **Phase 1 (data preparation)** and **Phase 2 (model training,
evaluation, TFLite export)** — no Android app yet, that's a later phase. See `PLAN.md` for
the full design history and decisions.

## Known substitution: Presage SDK → open-source CHROM rPPG

The original report specifies the commercial Presage SDK as the rPPG engine. We don't have
a license for it, so Phase 1 uses an open-source rPPG algorithm (CHROM, de Haan & Jeanne
2013) instead — swappable for Presage SDK later if a license is obtained.

**Unresolved consequence for Phase 2**: the trained classifier (below) learns from
CHROM-derived HRV feature distributions. At real deployment, the report specifies Presage
SDK running live on-device instead of CHROM — there's no guarantee Presage's HRV features
land in the same distribution CHROM's do, even though they're the same named columns
(`mean_hr_bpm`, `sdnn_ms`, etc.). This is a real train/deploy mismatch risk, not something
this project can resolve without Presage access — documented here so it isn't mistaken for
an oversight; re-validate the model against Presage-derived features before real
deployment.

**This has been validated against real contact ground truth, not just assumed to work.**
On the full UBFC-Phys cohort, s1-s20, 300 windows (`outputs/reports/rppg_validation_report.md`):

| Task | MAE vs. real BVP | Correlation (r) |
|---|---|---|
| T1 (rest, stationary) | 3.99 bpm | 0.74 |
| T2 (speech, active) | 11.07 bpm | 0.44 |
| T3 (arithmetic, active) | 8.46 bpm | 0.51 |

Overall: MAE 7.84bpm, r=0.54 — pulled down mainly by **s8, s9, and s14, all confirmed
outliers** (see below). 17 of 20 subjects (85%) are trusted; MAE across trusted-only
subjects is well under the overall figure since the 3 flagged subjects each run 17-31bpm
error. This per-subject variability (excluding the flagged 3) is actual evidence for why
the project's multi-modal (rPPG + blink/EAR) design matters: the behavioral path doesn't
share rPPG's motion-artifact and subject-dependent weaknesses, so fusing it in is expected
to help exactly where HRV alone gets unreliable.

### s8, s9, and s14 flagged as untrusted (rPPG/HRV only) — see `PLAN.md` for full writeup

`scripts/04_validate_rppg.py` computes a per-subject ground-truth-based trust flag
(`outputs/reports/subject_trust_flags.csv`): fraction of windows with >10bpm error. **s8 and
s9 are both 100%** (mean error 22.8 and 30.7bpm), **s14 is 66.7%** (mean error 17.7bpm, r
-0.61) vs. 0-47% for every other subject. s8 was diagnosed as the CHROM peak detector likely
double-counting a pronounced dicrotic-notch-like secondary bump in its pulse waveform
(`outputs/figures/s8_t1_diagnostic.png`) — drifting *upward within* each video. s9 fails
differently: *uniformly* overestimated from the first window across all three tasks (e.g. T1
~110-127bpm estimated vs. real ~96-101bpm) rather than drifting. s14 is a third distinct
signature (negative correlation with ground truth) found once the cohort reached 14
subjects. None are face-tracking failures (99-100% detection throughout) or data-corruption
artifacts (all have complete, verified frame counts) — three independent real signal issues,
not the same bug repeating. **Decision: peak-detection parameters remain frozen while data
collection continues** (see the memory-crash writeup below — s9 was reprocessed multiple
times for an unrelated reason, and its trace was independently verified complete before
concluding this is a real signal issue, not leftover corruption). All three stay in the
dataset (behavioral/blink features unaffected, only rPPG/HRV suspect), raw video preserved
for all three, any future detector change must be validated against the full cohort before
being accepted — see `PLAN.md`'s explicit re-evaluation criteria, not yet acted on. A
general-purpose, ground-truth-free heuristic (`hr_range_flag` in `features.csv`) is also
available for future subjects with no contact ground truth, though it's weaker signal than
the trust flag above.

### Separate issue: memory-pressure crashes while processing s9/s10 (2026-07-24/25)

This machine has only ~7.3GB RAM. Processing many videos back-to-back within one long-running
`python scripts/03_run_pipeline.py` invocation eventually hit real OOM errors — sometimes a
loud crash (MediaPipe/XNNPack allocation failure), but at least once **silently**: OpenCV's
`cap.read()` returned "no more frames" under memory pressure without raising an exception, so
a truncated trace (as little as 4.4% of expected frames) got cached as if it were complete,
with no error logged. Caught only by manually auditing cached trace frame counts against each
video's expected count from `probe_video`.

**Fixes applied:**
- `pipeline.get_or_compute_trace()` now takes `expected_n_frames` and raises
  `IncompleteTraceError` (refusing to cache) if a freshly-computed trace is <98% of expected
  length — also re-validates existing cache files on read, so a stale truncated cache from
  before this fix gets automatically recomputed rather than silently trusted. 3 new unit
  tests (`test_pipeline_cache.py`) cover this directly with a mocked truncated extraction.
- `scripts/05_process_one_video.py` — processes exactly one subject+task per fresh Python
  process invocation, since isolating each video guarantees the OS fully reclaims memory
  between videos (this is what actually got s9/s10 processed once the detector's own bulk
  run started failing).
- All 30 cached traces were re-audited frame-by-frame against expected counts after this
  incident; all confirmed complete before regenerating `features.csv`.

## Status

- [x] UBFC-Phys s1-s20 downloaded, extracted, processed, zips deleted after extraction from
      both `data/raw/` and Downloads (raw video also deleted post-validation for all
      cleanly-trusted subjects — see retention policy below; ~14-18GB/subject steady-state
      only while raw video is briefly kept)
- [x] Data audit passed (video specs, ground truth, self-report files all confirmed)
- [x] Extraction pipeline built and validated end-to-end on real data
- [x] rPPG (CHROM) validated against real BVP ground truth across all 20 subjects — 17/20
      (85%) trusted, see table above and `outputs/reports/subject_trust_flags.csv`
- [x] Blink/EAR threshold calibrated against real data (0.09, see `data/interim/dev_scratch/ear_trace.png`)
- [x] Subject-wise train/val/test split actually run (`scripts/09_run_split.py`) — 14 train /
      3 val / 3 test subjects, written to `data/processed/splits/{train,val,test}.csv`
- [x] Batch extraction script (`scripts/02_batch_extract.py`) — drop multiple subject zips in
      `data/raw/`, one command extracts + deletes each
- [x] Data-quality flagging (`quality.py`) — ground-truth-based subject trust flags +
      ground-truth-free HR-range heuristic; s8, s9, s14 flagged, peak detector frozen (see above)
- [x] Trace completeness guard (`IncompleteTraceError`) + per-video isolated processing
      script (`scripts/05_process_one_video.py`) after a memory-pressure incident silently
      truncated 2 traces (see above) — all traces re-audited and confirmed complete
- [x] Automated memory-aware batch processor (`scripts/07_robust_batch_process.py`) —
      no more manual memory checks before each subject
- [x] Raw-video retention policy: delete after clean validation, keep only for
      flagged/borderline subjects (see PLAN.md) — required a manifest-persistence fix
      (`datasets/manifest.py`) after this initially caused 8 subjects to silently vanish
      from `features.csv`; caught immediately via git diff, fixed, verified bit-identical
- [x] Git tracking `features.csv`/reports/figures on purpose — real version history
      instead of silent overwrites (initial commit `986dd22`)
- [x] Standalone own-recording test tool (`scripts/08_test_own_recording.py`) — runs the same
      pipeline on an arbitrary video outside the dataset manifest, for real-world (phone/
      webcam) plausibility checks with no ground truth (see `outputs/reports/own_recording_test_report.md`)
- [x] 44/44 unit tests passing
- [x] ~~More subjects — targeting ~15-20~~ — reached 20, target met; label balance per
      subject is still noisy in places (some subjects get 0 "High" windows purely from where
      the median split falls) — expected behavior of a per-subject median split, not a bug
- [ ] Full 56-subject batch run — not planned; 20 subjects was the agreed Phase 1 target,
      further scaling is a Phase 2+ decision, not a blocker here
- [ ] Re-evaluate peak-detection parameters — Phase 2 Round 1 didn't turn up a compelling
      reason to (see below): excluding the 3 flagged subjects already recovers most of the
      accuracy gap via the ablation study, and remaining model variance looks more like
      small-N/label-noise than an rPPG algorithm problem. Left open for a future round if
      accuracy needs improving further, not treated as urgent.

## Phase 2: Model Training, Evaluation, and TFLite Export

Scope (deliberately tight, mirroring Phase 1's "data only" discipline): train a
classifier on Phase 1's `features.csv`, evaluate it rigorously, export a verified
`.tflite` file. **Not** the Android app, not a backend/database — those are later phases.
Full design reasoning in `PLAN.md`'s "Phase 2: Modeling design decisions" section.

**"Multi-Model" in the project title means multi-*modal* fusion** (HRV + blink/EAR
features concatenated into one vector, StandardScaler-fused per the report's spec), fed
into a **single** classifier — not multiple algorithms or an ensemble.

**Round 1 — four candidates, neutral selection**: Logistic Regression, Random Forest,
SVM, and a small MLP, all left at simple default hyperparameters (no tuning), compared via
5-fold subject-grouped cross-validation (`scripts/10_evaluate_candidates.py`, full results
in `outputs/reports/model_comparison_report.md`). Rerun 2026-08-02 with baseline-relative
features (see below) on the completed 56-subject dataset:

| Model | Full-cohort Macro-F1 | Trusted-only Macro-F1 | Exportable |
|---|---|---|---|
| Logistic Regression | 0.579 | 0.559 | No¹ |
| Random Forest | 0.587 | 0.538 | No¹ |
| SVM (RBF) | 0.593 | 0.579 | No¹ |
| MLP (untuned) | 0.607 | 0.609 | Yes |
| MLP (Round 2 tuned, see below) | 0.626 | 0.599 | Yes |
| Dummy (majority class) | 0.183 | 0.184 | — |

¹ Not natively convertible via `tf.lite.TFLiteConverter` — the sklearn-tree-to-TFLite
path (`tensorflow_decision_forests`) has no Windows pip wheel, a concrete blocker on this
dev machine.

All four candidates clearly beat the dummy baseline, and **both cohort views agree MLP is
the winner** — a clean result, not a close call requiring a deployability compromise.

**⚠️ Historical correction (2026-07-27, on the 20-subject dataset)**: the final model's
reported held-out accuracy was originally wrong (bug in `11_train_final_model.py` scored a
throwaway retrained MLP instead of the actual saved model) — fixed via
`evaluate.evaluate_fitted_model()` + regression test. Full writeup in `PLAN.md`'s "Bug
found during a code audit" section.

**Bug found on the initial 56-subject rerun (2026-07-31)**: the MLP's first held-out
check showed **0% recall on "High"** — a real single-run-variance failure, not caught by
CV since CV pools 5 different train/val draws. Fixed with `class_weight="balanced"`
(`config.modeling.mlp.class_weight`) plus a 7-seed trial search in
`11_train_final_model.py` (`config.modeling.mlp.seed_trials`) that scores each seed
against `splits/val.csv` (never the test set) and keeps the one with the best minimum
per-class recall, not just best macro-F1.

**Accuracy investigation (2026-08-02)**: two hypotheses for what was capping accuracy
were tested empirically, not just reasoned about. (1) *Global-median self-report labels
mix cross-subject reporting-style differences into the Moderate/High split* — tested a
per-subject-relative alternative (`labeling.py`'s `per_subject_relative` split method);
**made things worse** (macro-F1 dropped ~0.03-0.05), so median stayed the default, but the
tested/working alternative is kept in the codebase for later. (2) *Absolute HRV/blink
features force the model to learn to ignore large between-subject baseline variance* —
tested replacing each feature with a delta from the subject's own T1 (resting) mean
(`modeling/features.to_baseline_relative`, `config.modeling.baseline_relative_features`);
**worked clearly**: all four candidates improved on both cohort views (full-cohort best
0.577→0.607, trusted-only best 0.579→0.609). **Real deployment consequence**: the model
now needs a per-user resting-state calibration recording before it can predict on live
data — not a one-shot cold-start predictor. Documented in `final_model_report.md`/
`tflite_export_report.md` and `PLAN.md`'s "Accuracy investigation" section.

**Round 2 — MLP hyperparameter tuning (2026-08-03)**: swept 10 candidate configs via the
same CV methodology; `[24,4]` hidden units + dropout 0.3 won clearly on both cohort views
(full macro-F1 0.631, trusted 0.630, vs. untuned defaults' 0.620/0.594). A refinement pass
found a config that looked even better in CV but **regressed on the actual held-out test**
after retraining (0.551 vs 0.611) — reverted. This surfaced a bigger, more important
finding: rerunning the *identical* config multiple times gave meaningfully different
held-out results (macro-F1 ranging ~0.55-0.65) since TensorFlow isn't bit-reproducible
across process invocations even with a fixed seed, and the validation set (8 subjects) is
small enough that a wider seed search (tried raising `seed_trials` 7→25) started
overfitting the validation set itself rather than finding genuine improvements — the seed
with the single best validation score produced the *worst* held-out result of the whole
investigation. Reverted `seed_trials` to a fixed, principled 7 and accepted the next run's
result without further cherry-picking. Full writeup, including why this matters
methodologically, in `PLAN.md`'s "Round 2" section.

**Final result (Round 2, 11-feature model, superseded by Phase 3 below)**: held-out test
accuracy 0.652, macro-F1 0.648, across 9 repeated runs mean macro-F1 0.601 (std 0.040).
See `PLAN.md`'s "Round 2" section for the full instability writeup — the same discipline
(accept the run, characterize the distribution, don't cherry-pick) carries into Phase 3.

**Export**: `scripts/12_export_tflite.py` converts `models/stress_mlp.keras` →
`models/stress_classifier.tflite` (dynamic-range quantized) and verifies every held-out
test sample's predicted class matches the pre-conversion model exactly before trusting the
file (`outputs/reports/tflite_export_report.md`) — result: 0 mismatches, 0.0 probability
drift, every time this has been run. This proves the conversion is numerically faithful,
**not** that the underlying model is highly accurate — see the distributions for that.

**Artifacts**: `models/stress_mlp.keras` (trained model), `models/model_card.json`
(feature order, label order, training subjects, chosen seed, baseline-relative flag, git
commit — the contract any future Android integration must follow exactly),
`models/stress_classifier.tflite` + `models/stress_classifier_meta.json` (the deployable
file + its metadata).

**Known limitations, documented not hidden**: current real ceiling is pooled 5-fold CV
macro-F1 ~0.63 (MLP, both cohort views), held-out ~0.60 mean across repeated final-model
training with real run-to-run variance (std ~0.04) — **not** the 90%+ some
stress-classification demos report; those typically use binary
classification or contact-sensor ground truth, neither of which applies here. This is
3-class classification from camera-derived (not contact-sensor) physiological proxies
against self-report-derived (not clinically diagnosed) labels — an inherently noisy setup.
The CHROM (training) vs. Presage (deployment) rPPG mismatch above remains unresolved.

**Code audit before scaling past 20 subjects (2026-07-27)**: prompted by the tertile
labeling crash (see Phase 1 section above), an audit turned up the final-model accuracy
bug described above, plus several lower-severity findings — `labeling.py`'s `task_based`
strategy crashes via its real call path (untested), config values
(`modeling.candidates`/`selected_model`) aren't validated against typos. Full list and
reasoning in `PLAN.md`.

**⚠️ `pipeline.py` NaN-frame-dropping bug — fixed 2026-08-02**: the same audit found that
`pipeline.py` dropped scattered face-tracking-loss frames before CHROM processing without
accounting for the resulting timing gap (compacting the array while still assuming the
original fps), verified to cause ~13bpm HR errors in a synthetic test — plausibly a real
contributor to T2's already-higher error and the persistent Moderate/High classification
weakness. **Fixed** by interpolating across gaps instead of dropping them
(`tests/test_pipeline_frame_drops.py` proves the fix recovers the true rate within 5bpm
where the old code was off by ~13bpm on identical synthetic data). **This does not
retroactively change `features.csv`** — all 830 currently-labeled rows were computed with
the old code; applying the fix for real requires reprocessing every subject's raw video,
which this laptop can't do alone (raw video for the 40 trusted subjects was already
deleted per the retention policy). Next step: the teammate's laptop, which kept all raw
video for s31–s56, reprocesses that subset first as a cheap (zero new downloads)
before/after test of whether the fix is worth a full redownload-and-reprocess pass.

## Phase 3: Android App (in progress)

**Scope confirmed with the student**: on-device Android app only — no backend, no
database. Matches the privacy-first, fully-offline narrative and what's actually been
built (a camera-only, non-contact model). No Android SDK/Gradle/emulator is available on
this dev machine — Kotlin/Gradle source is written here but built, run, and tested by the
student in their own Android Studio.

**Architecture change: Presage SmartSpectra SDK access simplified the physiological
side.** The student got access to Presage's real SmartSpectra Android SDK — the SDK the
original project report always intended for deployment (CHROM was only ever Phase 1's
offline stand-in, never meant to ship). Its `Cardio`/`Hrv` proto exposes `pulseRate`,
`sdnn`, and `rmssd` directly, but **not** `pnn50`, `lf`, or `hf` (no raw beat-to-beat
timing exposed), and its blink signal is a per-frame boolean, not a continuous EAR value.

**Final deployable feature set is 7, not 11**: `blink_rate_per_min, ear_mean, ear_std,
ear_min, mean_hr_bpm, sdnn_ms, rmssd_ms`. Split hierarchically:
- **Presage SmartSpectra SDK** → `mean_hr_bpm`, `sdnn_ms`, `rmssd_ms` (replaces hand-porting
  CHROM + Butterworth bandpass filtering + peak detection + HRV math to Kotlin entirely)
- **Our own MediaPipe FaceLandmarker pass** (same `.task` model, same landmark indices as
  `face_mesh.py`, same EAR formula as `behavioral/ear.py`) → `blink_rate_per_min`,
  `ear_mean`, `ear_std`, `ear_min` — kept separate from Presage's blink signal because
  `ear_mean` was the single highest-importance feature of the original 11, and Presage's
  differently-thresholded blink boolean can't reconstruct it

**Verified before committing, not assumed**: CV with the reduced set gave full-cohort
macro-F1 0.610 (vs 0.626 with all 11) and trusted-only 0.608 (*up* from 0.599) — dropping
`pnn50_pct`/`lf_power`/`hf_power`/`lf_hf_ratio` cost almost nothing, consistent with their
near-zero permutation importance found earlier. MLP re-selected (only exportable
candidate; competitive with SVM on the one view SVM edges it, 0.600 vs 0.602).

**Final deployed model**: 9 repeated training runs to characterize the new feature set's
distribution (mean macro-F1 0.612, std 0.061, range 0.534–0.706 — comparable to, arguably
better than, the 11-feature model's), then one more official run accepted without
cherry-picking: **held-out accuracy 0.674, macro-F1 0.653**, confusion matrix
`[[34,6,5],[2,14,24],[1,6,43]]` (Relaxed 75.6% / Moderate 35% / High 86% recall). TFLite
re-exported and verified (`all_match=True`, 0 mismatches, 3.9KB).

**Unresolved risk carried forward**: the model was trained on CHROM + our own hand-rolled
EAR features; Presage's proprietary HR/HRV algorithm will almost certainly compute
slightly different numbers than CHROM did for the same physical signal. This is the exact
"training vs. deployment signal source mismatch" flagged as a risk since Phase 1 — now
concrete for 3 of the 7 features rather than theoretical. Only resolvable by testing the
built app against real Presage output, once it exists.

**New requirement (inherited from the baseline-relative-features decision, unaffected by
the Presage change)**: the app needs a resting-state calibration flow — record ~60s of
baseline before the first live prediction, store per-feature means, subtract from every
subsequent window. Not a one-shot cold-start predictor.

Full architecture writeup, including the exact `Hrv`/`Cardio`/`Face` proto schema that
drove these decisions, in `PLAN.md`'s "Phase 3" section.

## Dataset: UBFC-Phys

Primary dataset for Phase 1: **UBFC-Phys** (Meziati Sabour et al., 2021, *IEEE Trans.
Affective Computing*). 56 subjects x 3 tasks (T1 = rest, T2 = speech, T3 = mental
arithmetic — a Trier Social Stress Test variant), 168 videos, with wristband BVP + EDA
ground truth (Empatica E4: BVP @64Hz, EDA @4Hz) and per-task self-reported anxiety scores
(pre/post, one row per task in `selfReportedAnx_s<N>.csv`).

Cite: Meziati Sabour, R., Benezeth, Y., De Oliveira, P., Chappé, J., & Yang, F. (2021).
"UBFC-Phys: A Multimodal Database For Psychophysiological Studies Of Social Stress."
*IEEE Transactions on Affective Computing*.

### How to get more subjects

1. Free account at https://ieee-dataport.org → UBFC-Phys dataset page
   (https://ieee-dataport.org/open-access/ubfc-phys-2) → download `s<N>.zip` via the
   regular browser download (AWS S3 access needs a paid subscription, not available on a
   free account — use the plain "Download Files" list instead).
2. Each zip is ~13-17GB. Save it into `data/raw/s<N>.zip`, then extract:
   ```bash
   python -c "import zipfile; zipfile.ZipFile('data/raw/s<N>.zip').extractall('data/raw/ubfc_phys/')"
   ```
3. Confirmed file layout inside each subject folder:
   ```
   s<N>/vid_s<N>_T{1,2,3}.avi              -- 1024x1024 @35.14Hz, 180s (3min) each
   s<N>/bvp_s<N>_T{1,2,3}.csv              -- headerless, 64Hz BVP waveform
   s<N>/eda_s<N>_T{1,2,3}.csv              -- headerless, 4Hz EDA trace
   s<N>/info_s<N>.txt                      -- 5 lines: id, sex, group, date, time
   s<N>/selfReportedAnx_s<N>.csv           -- headerless, 1 row per task: "pre,post"
   ```

### Optional secondary dataset: UBFC-rPPG

Not currently used (UBFC-Phys's own BVP ground truth is sufficient for validation). Would
be useful only for a larger/more diverse rPPG-accuracy cross-check. Access is by emailing
the dataset authors (https://sites.google.com/view/ybenezeth/ubfcrppg) for a Google Drive
link. Would go in `data/raw/ubfc_rppg/`.

## Storage note

`data/raw/` and `data/interim/` are NTFS junctions pointing to `C:\devdata\majorpresage\`,
**outside** OneDrive's sync tree (this repo itself lives under `OneDrive\Desktop\...`).
This is deliberate: raw video is large (~15GB/subject) and disposable (the cached per-frame
trace under `data/interim/` is what actually matters after extraction), so it shouldn't get
uploaded to OneDrive. Just use the normal `data/raw/...` paths in code and scripts — the
junction makes it transparent. Only `data/processed/` (small, final outputs) lives directly
in the synced repo folder.

## Repo layout

```
config/config.yaml       # single source of truth: paths, EAR threshold, rPPG band, windowing, labeling, modeling
data/raw/ubfc_phys/      # extracted subject folders (gitignored — large)
data/interim/            # cached per-video per-frame traces (parquet, gitignored)
data/processed/          # features.csv / features_all.csv / splits/ (tracked in git)
models/                  # face_landmarker.task (gitignored, re-downloadable) + trained
                          # artifacts (tracked: stress_mlp.keras, model_card.json,
                          # stress_classifier.tflite, stress_classifier_meta.json)
src/stresspipe/          # pipeline package
  face_mesh.py            # shared MediaPipe pass: EAR + skin-ROI RGB extraction
  behavioral/              # ear.py, blink_detector.py, features.py
  physiological/           # rppg_chrom.py, signal_processing.py, hrv_features.py
  datasets/ubfc_phys.py    # dataset loader -> manifest
  labeling.py              # Relaxed/Moderate/High assignment strategies
  pipeline.py               # ties it together -> features.csv
  windowing.py, split.py, config.py
  validation/rppg_validate.py
  modeling/                # Phase 2: features.py, data.py, train.py, evaluate.py, export_tflite.py
scripts/                 # 00_audit_data.py ... 12_export_tflite.py (see Running section)
tests/                    # 44 unit tests (Phase 1: EAR, CHROM, HRV, windowing, labeling,
                          # split, quality, pipeline-cache guard, manifest, memory_utils;
                          # Phase 2: modeling features/data/evaluate, tflite export) --
                          # synthetic data, no real video or trained model needed
outputs/                 # figures, reports (features.csv/reports/figures tracked in git; raw logs gitignored)
```

## `data/processed/features.csv` schema

One row per (subject, task, 60-second window, 30s stride):

| Column | Meaning |
|---|---|
| `dataset`, `subject_id`, `task`, `window_idx`, `window_start_sec`, `window_end_sec` | identifiers |
| `mean_hr_bpm`, `sdnn_ms`, `rmssd_ms`, `pnn50_pct`, `lf_power`, `hf_power`, `lf_hf_ratio` | HRV features from CHROM rPPG |
| `hrv_freq_domain_reliable` | False for 60s windows (Task Force 1996 recommends ≥5min for stable LF/HF) — informative-but-noisy, not a hard filter |
| `n_peaks_detected` | pulse peaks found in the window; sanity-check against `mean_hr_bpm` |
| `blink_count`, `blink_rate_per_min`, `ear_mean`, `ear_std`, `ear_min` | behavioral features |
| `frac_frames_face_detected` | data quality; low values mean MediaPipe lost the face |
| `hr_range_bpm`, `hr_range_flag` | ground-truth-free quality heuristic: max-min `mean_hr_bpm` within the same subject+task video; flagged if >15bpm. Weaker signal than `outputs/reports/subject_trust_flags.csv` (ground-truth-based) — see the s8 writeup above |
| `self_report_pre`, `self_report_post` | per-task anxiety self-report (used by the labeling strategy) |
| `label` | Relaxed / Moderate / High |
| `has_label` | False for rows the labeling strategy couldn't assign (kept in `features_all.csv` only) |

`data/processed/splits/{train,val,test}.csv` hold the same columns, subject-wise split
(70/15/15 by subject count — 14/3/3 of 20 subjects, seed 42) via `scripts/09_run_split.py`.
Split assignment ignores trust flags — s8/s9/s14 (flagged) land in train/train/val
respectively. Phase 2's `modeling/data.filter_trusted()` does the actual exclusion for
training (see the Phase 2 section above); the split files themselves stay unfiltered so
the ablation comparison (full cohort vs. trusted-only) has something to compare against.

**Not every column above is a Phase 2 model input** — `modeling/features.py`'s
`MODEL_FEATURES` (11 columns) excludes `self_report_pre`/`self_report_post` (label
leakage — they're literally what `label` was derived from), `hrv_freq_domain_reliable`
(constant `False` for every row), `n_peaks_detected` (r=0.999 with `mean_hr_bpm` given
fixed 60s windows), `hr_range_bpm`/`hr_range_flag`/`frac_frames_face_detected` (QC
signals, not physiology), and `blink_count` (numerically identical to
`blink_rate_per_min` since windows are a constant 60s).

## Setup

```bash
python -m venv .venv
.venv/Scripts/activate       # or `source .venv/Scripts/activate` in Git Bash
pip install -r requirements.txt
pip install -e .
```

Also needs the MediaPipe face landmark model (not in the pip package):
```bash
curl -L -o models/face_landmarker.task \
  https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task
```

`requirements.txt` includes `tensorflow==2.18.0` for Phase 2 (MLP training + TFLite
export) — this forced a `numpy` downgrade from 2.5.1 to 2.0.2 to satisfy TF's own
compatibility pin; verified via the full test suite that this didn't affect Phase 1's
pipeline. Tabular MLP training itself is trivial (300 rows, seconds), not a repeat of
Phase 1's per-video MediaPipe memory pressure — the only cost is TensorFlow's larger
one-time install size.

## Running

```bash
python scripts/00_audit_data.py data/raw/s1.zip      # inspect a subject zip before trusting it
python scripts/02_batch_extract.py                     # extract any *.zip sitting in data/raw/, delete after
python scripts/07_robust_batch_process.py              # regenerate all missing/incomplete traces (see below)
python scripts/03_run_pipeline.py                       # build manifest -> features.csv (~19min/subject if uncached)
python scripts/04_validate_rppg.py                     # CHROM vs real BVP ground truth
python scripts/06_eda_report.py                        # class balance, distributions, correlation
python scripts/09_run_split.py                         # subject-wise train/val/test split -> data/processed/splits/
python scripts/08_test_own_recording.py video1.mp4 ...  # plausibility-test the pipeline on an arbitrary video (no ground truth)

# Phase 2: model training, evaluation, TFLite export
python scripts/10_evaluate_candidates.py               # compare 4 candidates via subject-grouped CV -> model_comparison_report.md
python scripts/11_train_final_model.py                  # train cfg.modeling.selected_model on splits/train.csv -> models/
python scripts/12_export_tflite.py                      # convert to TFLite + verify predictions match -> models/stress_classifier.tflite

pytest tests/ -v                                        # 44 unit tests, synthetic data, seconds not minutes
```

### `scripts/07_robust_batch_process.py` — automated, memory-aware processing

Replaces manually checking memory before every video (what we did by hand for s1-s10).
Finds every (subject, task) without a complete cached trace, and for each one: checks free
"available commit" memory via `memory_utils.get_memory_status()` (ctypes
`GlobalMemoryStatusEx`, same API Task Manager uses), waits up to 5 minutes if below 1.5GB
(polling every 20s), then runs it in an isolated subprocess. On failure, retries up to 4
times with a 15s pause between attempts (re-checking memory each time) before giving up and
flagging that video for manual attention — everything else in the batch keeps going
regardless. Safe to interrupt and re-run: already-complete traces are skipped.

The 1.5GB threshold and retry counts are empirical, calibrated from the 2026-07-25
reproducibility check (processing succeeded consistently above ~1.9GB available commit
memory, failed below ~1.3GB, on this specific 7.3GB-RAM machine) — adjust
`MIN_SAFE_AVAIL_GB` in the script if running on different hardware.

Note: MediaPipe processing is CPU-bound at ~60ms/frame (~6.4 min per 3-minute video). The
very first run in a fresh process occasionally hits a long stall (~70min observed once) from
MediaPipe's telemetry uploader failing to reach Google's servers and retrying with a long
timeout — harmless but slow; it has not recurred on any subsequent run.
