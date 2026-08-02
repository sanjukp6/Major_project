"""Canonical model-input feature list for Phase 2 -- single source of truth shared by
train.py, evaluate.py, and export_tflite.py so nobody re-lists feature names inline."""
import numpy as np
import pandas as pd

ID_COLUMNS = ["dataset", "subject_id", "task", "window_idx", "window_start_sec",
              "window_end_sec", "video_path", "fps"]

# self_report_pre/post is literally what `label` was derived from (median split) --
# using them as model inputs would be leakage.
LEAKAGE_COLUMNS = ["self_report_pre", "self_report_post"]

LABEL_COLUMNS = ["label", "has_label"]

# Excluded with documented rationale -- not identifiers/leakage, but not real per-window
# predictive signal either. Named constants (not silently dropped) so a future revisit is
# a one-line change, not a rediscovery.
QC_ONLY_COLUMNS = [
    "frac_frames_face_detected",   # tracking quality, not a stress signal
    "hrv_freq_domain_reliable",    # constant False across all 300 rows -- zero variance
    "hr_range_bpm", "hr_range_flag",  # cross-window QC heuristic, not per-window signal
    "n_peaks_detected",            # r=0.999 with mean_hr_bpm given fixed 60s windows -- redundant
]

# blink_count is numerically identical to blink_rate_per_min for every row (windows are a
# constant 60s, so rate == count) -- perfectly collinear, keep only the rate.
REDUNDANT_COLUMNS = ["blink_count"]

MODEL_FEATURES = [
    "blink_rate_per_min", "ear_mean", "ear_std", "ear_min",
    "mean_hr_bpm", "sdnn_ms", "rmssd_ms", "pnn50_pct",
    "lf_power", "hf_power", "lf_hf_ratio",
]  # order matters -- this exact order is what gets baked into the exported model

LABEL_ORDER = ["Relaxed", "Moderate", "High"]  # index 0/1/2 of the model's output layer


BASELINE_TASK = "T1"  # resting task -- used as each subject's own physiological baseline


def to_baseline_relative(df: pd.DataFrame, feature_cols: list[str] = MODEL_FEATURES,
                          baseline_task: str = BASELINE_TASK) -> pd.DataFrame:
    """Re-expresses each feature column as a delta from that subject's own baseline_task
    (T1, the resting/relaxed task) mean, instead of an absolute value. Baseline HR/HRV/blink
    rate varies hugely between people -- an absolute mean_hr_bpm of 90 might be resting for
    one subject and already elevated for another -- so the model has to spend capacity
    learning to ignore that between-subject nuisance variance when it's given raw values.
    Verified empirically on the real 56-subject dataset: all four Round 1 candidates
    improved on both the full-cohort and trusted-only CV views after this transform (see
    PLAN.md's "Baseline-relative features" section for the numbers).

    Deployment consequence, not just a training detail: a model trained on baseline-relative
    features needs that same per-subject T1 baseline at inference time too -- i.e. a short
    resting-state calibration recording per user before the app can predict on live data,
    not a one-shot cold-start prediction on a stranger's video. Documented, not silently
    introduced -- see the "Deployability" implications this adds in PLAN.md.

    Raises if any subject in `df` has no baseline_task rows at all (fail loud rather than
    silently producing NaN deltas for that subject)."""
    missing_baseline = set(df["subject_id"]) - set(df.loc[df["task"] == baseline_task, "subject_id"])
    if missing_baseline:
        raise ValueError(
            f"Subjects with no '{baseline_task}' rows to compute a baseline from: "
            f"{sorted(missing_baseline)}"
        )
    baseline = df.loc[df["task"] == baseline_task].groupby("subject_id")[feature_cols].mean()
    baseline_aligned = baseline.reindex(df["subject_id"]).reset_index(drop=True)

    out = df.reset_index(drop=True).copy()
    out[feature_cols] = out[feature_cols].reset_index(drop=True) - baseline_aligned[feature_cols]
    return out


def resolve_feature_cols(cfg) -> list[str]:
    """config.yaml documents modeling.features as an override for rerunning an ablation
    without a code change ("null = use MODEL_FEATURES default"), but nothing actually read
    it -- setting it silently did nothing. This is the one place that resolves it, used by
    every Phase 2 script so the override reaches training/evaluation/export consistently."""
    return cfg.modeling.features or MODEL_FEATURES


def select_features(df: pd.DataFrame, feature_cols: list[str] = MODEL_FEATURES) -> pd.DataFrame:
    missing = [c for c in feature_cols if c not in df.columns]
    if missing:
        raise ValueError(f"features.csv is missing required model columns: {missing}")

    subset = df[feature_cols]
    nan_cols = subset.columns[subset.isna().any()].tolist()
    if nan_cols:
        raise ValueError(f"NaN values found in required model columns: {nan_cols}")

    return subset


def get_feature_label_arrays(
    df: pd.DataFrame, feature_cols: list[str] = MODEL_FEATURES, label_col: str = "label",
) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    X = select_features(df, feature_cols).to_numpy(dtype=float)

    unknown = set(df[label_col]) - set(LABEL_ORDER)
    if unknown:
        raise ValueError(f"Unexpected label values not in LABEL_ORDER: {unknown}")
    label_to_idx = {label: i for i, label in enumerate(LABEL_ORDER)}
    y = df[label_col].map(label_to_idx).to_numpy(dtype=int)

    groups = df["subject_id"].to_numpy()
    return X, y, groups
