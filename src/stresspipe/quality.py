"""Data-quality flagging. Two independent mechanisms:

1. Ground-truth-based (only possible because UBFC-Phys provides real BVP for every
   subject) -- the reliable signal. Per-subject fraction of validated windows where our
   CHROM HR estimate is off by more than `error_threshold_bpm` from the real BVP-derived
   HR. This is what actually caught s8 (100% of its windows bad vs. 0-27% for everyone
   else) -- a simple window-to-window HR jump heuristic did NOT cleanly separate it
   (s2/T2 jumps just as much despite s2 being one of the best-validated subjects), so
   don't rely on that alone.

2. Ground-truth-free heuristic (usable on future subjects / real deployment where no
   contact ground truth exists) -- total HR range within a single video's windows. Weaker
   and noisier than (1) -- flag it as "worth a second look", not a hard exclusion.
"""
import pandas as pd

DEFAULT_ERROR_THRESHOLD_BPM = 10.0
DEFAULT_BAD_FRACTION_THRESHOLD = 0.5
DEFAULT_HR_RANGE_FLAG_BPM = 15.0


def subject_trust_summary(validation_windows: pd.DataFrame,
                           error_threshold_bpm: float = DEFAULT_ERROR_THRESHOLD_BPM,
                           bad_fraction_threshold: float = DEFAULT_BAD_FRACTION_THRESHOLD) -> pd.DataFrame:
    """Per-subject fraction of ground-truth-validated windows with |our_hr - gt_hr| >
    error_threshold_bpm. `trusted=False` when that fraction exceeds bad_fraction_threshold
    -- these subjects' rPPG/HRV features should be treated as suspect for Phase 2 (their
    behavioral/blink features are unaffected and remain usable)."""
    df = validation_windows.copy()
    df["abs_err"] = (df["our_hr_bpm"] - df["gt_hr_bpm"]).abs()
    df["bad_window"] = df["abs_err"] > error_threshold_bpm

    summary = df.groupby("subject_id").agg(
        n_windows=("abs_err", "size"),
        bad_window_fraction=("bad_window", "mean"),
        mean_abs_err_bpm=("abs_err", "mean"),
    ).reset_index()
    summary["trusted"] = summary["bad_window_fraction"] <= bad_fraction_threshold
    return summary.sort_values("bad_window_fraction", ascending=False)


def add_hr_range_flag(features: pd.DataFrame, threshold_bpm: float = DEFAULT_HR_RANGE_FLAG_BPM) -> pd.DataFrame:
    """Adds hr_range_bpm (max-min mean_hr_bpm within the same subject+task video) and
    hr_range_flag (True if that range exceeds threshold_bpm) to every row. Ground-truth-free,
    so usable on any subject including ones without contact ground truth -- but weaker
    signal than subject_trust_summary; treat as "worth a second look", not exclusion."""
    out = features.copy()
    ranges = out.groupby(["dataset", "subject_id", "task"])["mean_hr_bpm"].transform(
        lambda x: x.max() - x.min()
    )
    out["hr_range_bpm"] = ranges
    out["hr_range_flag"] = out["hr_range_bpm"] > threshold_bpm
    return out
