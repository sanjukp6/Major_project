"""Compares our CHROM-derived HR against each video's real contact ground truth (BVP),
per window, to produce the accuracy evidence for the Presage-SDK substitution decision."""
from pathlib import Path

import numpy as np
import pandas as pd
from scipy.stats import pearsonr

from stresspipe.config import Config
from stresspipe.physiological.hrv_features import compute_hrv_manual
from stresspipe.physiological.rppg_chrom import chrom_pulse_signal
from stresspipe.physiological.signal_processing import bandpass_filter, detect_peaks, rr_intervals_ms
from stresspipe.pipeline import MIN_VALID_FRAMES_FRAC
from stresspipe.windowing import make_windows

BVP_FS_HZ = 64.0  # confirmed from s1: 11520 rows / 180s


def _ground_truth_hr_for_window(bvp: np.ndarray, fs: float, start_sec: float, end_sec: float) -> float:
    start_idx, end_idx = int(start_sec * fs), int(end_sec * fs)
    segment = bvp[start_idx:end_idx]
    if len(segment) < fs * 5:  # need at least a few seconds to find any peaks at all
        return np.nan
    filtered = bandpass_filter(segment, fs)
    peaks = detect_peaks(filtered, fs)
    rr = rr_intervals_ms(peaks, fs)
    return compute_hrv_manual(rr, window_sec=end_sec - start_sec)["mean_hr_bpm"]


def validate_video(video_row: pd.Series, trace: pd.DataFrame, cfg: Config) -> list[dict]:
    if video_row.gt_signal_type != "bvp" or not video_row.gt_signal_path:
        return []

    bvp = pd.read_csv(video_row.gt_signal_path, header=None)[0].values
    windows = make_windows(video_row.duration_sec, video_row.fps, cfg.windowing.window_sec,
                            cfg.windowing.stride_sec, cfg.windowing.drop_last_partial)

    rows = []
    for w in windows:
        window_trace = trace.iloc[w.start_frame:w.end_frame]
        n_frames = w.end_frame - w.start_frame
        roi = window_trace[["roi_r", "roi_g", "roi_b"]]
        n_valid = roi.notna().all(axis=1).sum()
        if n_valid < MIN_VALID_FRAMES_FRAC * n_frames:
            continue

        # Interpolate across face-tracking-loss gaps instead of dropping those frames --
        # see pipeline.py's process_video_row for the full rationale (same bug, duplicated
        # here since this module has its own independent windowing/CHROM pass for
        # ground-truth comparison rather than reusing process_video_row's).
        rgb = roi.interpolate(method="linear", limit_direction="both").values
        pulse = chrom_pulse_signal(rgb, video_row.fps, band=(cfg.rppg.band_low_hz, cfg.rppg.band_high_hz))
        peaks = detect_peaks(pulse, video_row.fps, cfg.rppg.min_hr_bpm, cfg.rppg.max_hr_bpm)
        rr = rr_intervals_ms(peaks, video_row.fps)
        our_hr = compute_hrv_manual(rr, window_sec=w.end_sec - w.start_sec)["mean_hr_bpm"]

        gt_hr = _ground_truth_hr_for_window(bvp, BVP_FS_HZ, w.start_sec, w.end_sec)

        if our_hr is not None and gt_hr is not None and not (np.isnan(our_hr) or np.isnan(gt_hr)):
            rows.append(dict(
                dataset=video_row.dataset, subject_id=video_row.subject_id, task=video_row.task,
                window_idx=w.window_idx, our_hr_bpm=our_hr, gt_hr_bpm=gt_hr,
            ))
    return rows


def summarize(results: pd.DataFrame) -> dict:
    if len(results) == 0:
        return {"n_windows": 0}
    err = results.our_hr_bpm - results.gt_hr_bpm
    r, _ = pearsonr(results.our_hr_bpm, results.gt_hr_bpm) if len(results) > 1 else (np.nan, np.nan)
    return dict(
        n_windows=len(results),
        mae_bpm=float(err.abs().mean()),
        rmse_bpm=float(np.sqrt((err ** 2).mean())),
        pearson_r=float(r),
    )
