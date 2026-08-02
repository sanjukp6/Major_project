"""Regression test for the pipeline.py bug documented in PLAN.md's "Phase 2 rerun on the
full 56-subject dataset" section: dropping NaN (face-tracking-loss) frames before CHROM
processing compacted the array, silently desyncing it from the fixed fps that
chrom_pulse_signal/detect_peaks assume -- a synthetic repro showed ~14bpm HR error at 15%
scattered (non-trailing) drops. The fix interpolates across gaps instead of dropping them,
keeping the array's length/timing intact."""
from types import SimpleNamespace
from unittest.mock import patch

import numpy as np
import pandas as pd

from stresspipe.pipeline import process_video_row

FPS = 30.0
DURATION_SEC = 30.0
N_FRAMES = int(FPS * DURATION_SEC)
TRUE_HR_BPM = 72.0


def _fake_cfg() -> SimpleNamespace:
    return SimpleNamespace(
        face_mesh=SimpleNamespace(min_detection_confidence=0.5, min_tracking_confidence=0.5),
        paths=SimpleNamespace(model_path="unused.task", interim_dir="unused"),
        windowing=SimpleNamespace(window_sec=DURATION_SEC, stride_sec=DURATION_SEC,
                                   drop_last_partial=True),
        ear=SimpleNamespace(threshold=0.2, min_consec_sec=0.10),
        rppg=SimpleNamespace(band_low_hz=0.7, band_high_hz=4.0, filter_order=3,
                              min_hr_bpm=40, max_hr_bpm=220),
    )


def _fake_row() -> pd.Series:
    return pd.Series(dict(
        dataset="ubfc_phys", subject_id="s_synthetic", task="T1",
        video_path="fake.avi", fps=FPS, duration_sec=DURATION_SEC, n_frames=N_FRAMES,
        self_report_pre=1.0, self_report_post=1.0,
    ))


def _synthetic_pulsatile_trace(scattered_nan_frac: float, seed: int = 0) -> pd.DataFrame:
    """A clean, known-frequency CHROM-recoverable RGB trace (see module docstring for why
    the R/G/B amplitude ratios below are safe -- CHROM's X/Y combination stays a scaled
    copy of the same underlying pulse for any ratios that don't exactly cancel), with a
    given fraction of frames scattered to NaN (not trailing -- mid-window gaps are exactly
    the case the old dropna-based code silently mishandled)."""
    t = np.arange(N_FRAMES) / FPS
    pulse = np.sin(2 * np.pi * (TRUE_HR_BPM / 60.0) * t)
    # R/G/B amplitude ratios (1.0, 2.0, 0.0) are chosen so CHROM's X=3Rn-2Gn and
    # Y=1.5Rn+Gn-1.5Bn coefficients land on opposite signs (-1 and 3.5) -- same-sign
    # coefficients make alpha=std(X)/std(Y) cancel a single monochromatic source to
    # exactly zero by construction (verified: X=a*p, Y=b*p for scalars a,b, so
    # alpha*Y = |a/b|*b*p, which equals a*p whenever a and b share a sign, zeroing
    # S=X-alpha*Y identically regardless of amplitude). Opposite signs avoid that
    # degenerate case and leave a clean, recoverable signal.
    roi_r = 140.0 * (1 + 0.03 * 1.0 * pulse)
    roi_g = 100.0 * (1 + 0.03 * 2.0 * pulse)
    roi_b = 90.0 * (1 + 0.03 * 0.0 * pulse)
    ear = np.full(N_FRAMES, 0.28)

    rng = np.random.RandomState(seed)
    n_nan = int(scattered_nan_frac * N_FRAMES)
    # Exclude the very first/last few frames from candidate gap positions so gaps are
    # genuinely scattered mid-window, not accidentally a trailing/leading run.
    candidate_idx = np.arange(5, N_FRAMES - 5)
    nan_idx = rng.choice(candidate_idx, size=n_nan, replace=False)
    roi_r[nan_idx] = np.nan
    roi_g[nan_idx] = np.nan
    roi_b[nan_idx] = np.nan

    return pd.DataFrame({
        "frame_idx": range(N_FRAMES), "face_detected": ~np.isnan(roi_r),
        "ear_avg": ear, "roi_r": roi_r, "roi_g": roi_g, "roi_b": roi_b,
    })


def _estimated_hr_bpm(scattered_nan_frac: float) -> float:
    trace = _synthetic_pulsatile_trace(scattered_nan_frac)
    with patch("stresspipe.pipeline.get_or_compute_trace", return_value=trace):
        rows = process_video_row(_fake_row(), _fake_cfg())
    assert len(rows) == 1
    hr = rows[0]["mean_hr_bpm"]
    assert hr is not None, "window should have enough valid frames to attempt CHROM"
    return hr


def test_clean_signal_recovers_true_hr():
    # Sanity check on the synthetic signal itself, no gaps at all.
    hr = _estimated_hr_bpm(scattered_nan_frac=0.0)
    assert abs(hr - TRUE_HR_BPM) < 2.0


def test_scattered_frame_drops_still_recover_accurate_hr():
    # This is the regression guard: at 15% scattered drops (below the 50% valid-frames
    # cutoff, so the window is NOT excluded), the old dropna-and-compact code measurably
    # corrupted the fps assumption (~14bpm error per PLAN.md's synthetic repro). With
    # interpolation instead of dropping, the array's timing stays intact and the estimate
    # should stay close to the true rate.
    hr = _estimated_hr_bpm(scattered_nan_frac=0.15)
    assert abs(hr - TRUE_HR_BPM) < 5.0


def test_too_many_missing_frames_still_excludes_the_window():
    # Above the 50% valid-frames cutoff, the window must still be excluded from CHROM
    # entirely (interpolating over that much missing data would be fabrication, not
    # recovery) -- this behavior is unchanged by the fix.
    trace = _synthetic_pulsatile_trace(scattered_nan_frac=0.6)
    with patch("stresspipe.pipeline.get_or_compute_trace", return_value=trace):
        rows = process_video_row(_fake_row(), _fake_cfg())
    assert rows[0]["mean_hr_bpm"] is None
    assert rows[0]["hrv_freq_domain_reliable"] is False
