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
