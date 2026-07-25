"""Per-window behavioral feature summary: blink rate + EAR stats."""
import numpy as np

from stresspipe.behavioral.blink_detector import detect_blinks


def compute_behavioral_features(ear: np.ndarray, fps: float, window_sec: float,
                                 ear_threshold: float, min_consec_sec: float = 0.10) -> dict:
    blinks = detect_blinks(ear, fps, ear_threshold, min_consec_sec)
    valid = ear[~np.isnan(ear)]
    return dict(
        blink_count=len(blinks),
        blink_rate_per_min=len(blinks) / window_sec * 60.0,
        ear_mean=float(np.mean(valid)) if len(valid) else np.nan,
        ear_std=float(np.std(valid)) if len(valid) else np.nan,
        ear_min=float(np.min(valid)) if len(valid) else np.nan,
        frac_frames_face_detected=len(valid) / len(ear) if len(ear) else 0.0,
    )
