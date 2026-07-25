"""Blink detection: EAR dips below a threshold for a minimum duration (Soukupova & Cech style).
Duration-based (not a fixed frame count) since UBFC-Phys is 35fps but other sources may differ."""
import numpy as np


def detect_blinks(ear: np.ndarray, fps: float, ear_threshold: float, min_consec_sec: float = 0.10) -> list[tuple[int, int]]:
    """Returns a list of (start_idx, end_idx) frame ranges, one per detected blink.
    NaN values (no face detected) break a run, same as EAR above threshold."""
    min_consec_frames = max(1, round(min_consec_sec * fps))
    below = np.nan_to_num(ear, nan=np.inf) < ear_threshold

    blinks = []
    run_start = None
    for i, is_below in enumerate(below):
        if is_below and run_start is None:
            run_start = i
        elif not is_below and run_start is not None:
            if i - run_start >= min_consec_frames:
                blinks.append((run_start, i))
            run_start = None
    if run_start is not None and len(below) - run_start >= min_consec_frames:
        blinks.append((run_start, len(below)))
    return blinks
