"""Regression test for the same NaN-frame-dropping bug fixed in tests/test_pipeline_frame_drops.py,
found duplicated in validate_video (rppg_validate.py has its own independent windowing/CHROM
pass for ground-truth comparison rather than reusing pipeline.py's process_video_row -- the
original pipeline.py fix did not automatically cover this file)."""
from types import SimpleNamespace

import numpy as np
import pandas as pd

from stresspipe.validation.rppg_validate import validate_video

FPS = 30.0
BVP_FS_HZ = 64.0
DURATION_SEC = 30.0
N_FRAMES = int(FPS * DURATION_SEC)
TRUE_HR_BPM = 72.0


def _fake_cfg() -> SimpleNamespace:
    return SimpleNamespace(
        windowing=SimpleNamespace(window_sec=DURATION_SEC, stride_sec=DURATION_SEC,
                                   drop_last_partial=True),
        rppg=SimpleNamespace(band_low_hz=0.7, band_high_hz=4.0, min_hr_bpm=40, max_hr_bpm=220),
    )


def _synthetic_pulsatile_trace(scattered_nan_frac: float, seed: int = 0) -> pd.DataFrame:
    # Same construction/rationale as test_pipeline_frame_drops.py's helper -- R/G/B ratios
    # (1.0, 2.0, 0.0) avoid CHROM's alpha-cancellation degenerate case (see that file's
    # docstring for the full derivation).
    t = np.arange(N_FRAMES) / FPS
    pulse = np.sin(2 * np.pi * (TRUE_HR_BPM / 60.0) * t)
    roi_r = 140.0 * (1 + 0.03 * 1.0 * pulse)
    roi_g = 100.0 * (1 + 0.03 * 2.0 * pulse)
    roi_b = 90.0 * (1 + 0.03 * 0.0 * pulse)

    rng = np.random.RandomState(seed)
    n_nan = int(scattered_nan_frac * N_FRAMES)
    candidate_idx = np.arange(5, N_FRAMES - 5)
    nan_idx = rng.choice(candidate_idx, size=n_nan, replace=False)
    roi_r[nan_idx] = np.nan
    roi_g[nan_idx] = np.nan
    roi_b[nan_idx] = np.nan

    return pd.DataFrame({"frame_idx": range(N_FRAMES), "roi_r": roi_r, "roi_g": roi_g, "roi_b": roi_b})


def _write_synthetic_bvp(tmp_path) -> str:
    n = int(BVP_FS_HZ * DURATION_SEC)
    t = np.arange(n) / BVP_FS_HZ
    bvp = np.sin(2 * np.pi * (TRUE_HR_BPM / 60.0) * t)
    path = tmp_path / "bvp.csv"
    pd.Series(bvp).to_csv(path, header=False, index=False)
    return str(path)


def _fake_row(gt_path: str) -> pd.Series:
    return pd.Series(dict(
        dataset="ubfc_phys", subject_id="s_synthetic", task="T1",
        duration_sec=DURATION_SEC, fps=FPS, gt_signal_type="bvp", gt_signal_path=gt_path,
    ))


def test_scattered_frame_drops_still_recover_accurate_hr(tmp_path):
    # Regression guard: at 15% scattered drops, the old dropna-and-compact code in
    # validate_video corrupted the fps assumption the same way pipeline.py's did. With
    # interpolation instead of dropping, our_hr_bpm should stay close to gt_hr_bpm (both
    # derived from the same true 72bpm signal).
    gt_path = _write_synthetic_bvp(tmp_path)
    trace = _synthetic_pulsatile_trace(scattered_nan_frac=0.15)
    rows = validate_video(_fake_row(gt_path), trace, _fake_cfg())

    assert len(rows) == 1
    assert abs(rows[0]["our_hr_bpm"] - TRUE_HR_BPM) < 5.0


def test_too_many_missing_frames_excludes_the_window(tmp_path):
    gt_path = _write_synthetic_bvp(tmp_path)
    trace = _synthetic_pulsatile_trace(scattered_nan_frac=0.6)
    rows = validate_video(_fake_row(gt_path), trace, _fake_cfg())
    assert rows == []
