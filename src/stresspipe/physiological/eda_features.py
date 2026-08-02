"""EDA (electrodermal activity / skin conductance) feature extraction.

UBFC-Phys provides EDA ground truth at 4Hz per subject/task -- discovered in the manifest
since Phase 1 (`eda_signal_path`) but never actually read anywhere until now. EDA is the
standard gold-standard signal for sympathetic arousal in psychophysiology, more specific to
"stress" than heart rate (which is confounded by speech/movement during T2/T3).

IMPORTANT: this is for LABEL validation/construction only, never a model input. The whole
point of this project is non-contact, camera-only inference -- EDA requires skin-contact
wristband electrodes and cannot be measured from video at deployment. Do not add anything
from this module to modeling/features.py's MODEL_FEATURES.
"""
import numpy as np
from scipy.signal import find_peaks

EDA_FS_HZ = 4.0  # matches datasets/ubfc_phys.py

MIN_SCR_DISTANCE_SEC = 1.0  # SCRs are physiologically at least ~1s apart
MIN_SCR_PROMINENCE = 0.01  # microSiemens; small bursts below this are treated as noise


def decompose_tonic_phasic(eda: np.ndarray, fs: float = EDA_FS_HZ) -> tuple[np.ndarray, np.ndarray]:
    """Per-window linear detrend for tonic (SCL, slow baseline drift), phasic is the
    residual (SCR bursts). A full low-pass Butterworth filter (the textbook approach --
    e.g. Boucsein, "Electrodermal Activity", 2012) needs several cycles of its cutoff
    period to avoid edge artifacts (a typical 0.05Hz tonic cutoff has a 20s period); a
    single 60s analysis window doesn't comfortably provide that -- verified empirically:
    it produced spurious phasic peaks near the window edges on a clean synthetic signal.
    A per-window linear fit is simpler and edge-robust at this window length, and slow
    tonic drift over 60s is well approximated by a straight line."""
    t = np.arange(len(eda)) / fs
    coeffs = np.polyfit(t, eda, 1)
    tonic = np.polyval(coeffs, t)
    phasic = eda - tonic
    return tonic, phasic


def compute_eda_features(eda: np.ndarray, fs: float = EDA_FS_HZ) -> dict:
    """scr_count/scr_amplitude_sum come from the phasic component (bursts = arousal
    events); tonic_mean/tonic_slope describe the slower background level. Returns NaN-safe
    defaults for windows too short to fit a trend meaningfully (needs a handful of
    seconds)."""
    min_len = int(fs * 2)
    if len(eda) < min_len:
        return dict(scr_count=0, scr_amplitude_sum=0.0,
                    tonic_mean=float(np.mean(eda)) if len(eda) else np.nan, tonic_slope=0.0)

    tonic, phasic = decompose_tonic_phasic(eda, fs)
    min_distance = max(1, int(fs * MIN_SCR_DISTANCE_SEC))
    peaks, props = find_peaks(phasic, distance=min_distance, prominence=MIN_SCR_PROMINENCE)
    amplitude_sum = float(props["prominences"].sum()) if len(peaks) else 0.0

    t = np.arange(len(eda)) / fs
    slope = float(np.polyfit(t, tonic, 1)[0])

    return dict(
        scr_count=int(len(peaks)),
        scr_amplitude_sum=amplitude_sum,
        tonic_mean=float(np.mean(tonic)),
        tonic_slope=slope,
    )
