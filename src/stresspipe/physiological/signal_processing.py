"""Shared signal-processing primitives for pulse signals (CHROM output or raw BVP ground truth)."""
import numpy as np
from scipy.signal import butter, find_peaks, sosfiltfilt


def bandpass_filter(x: np.ndarray, fs: float, low: float = 0.7, high: float = 4.0, order: int = 3) -> np.ndarray:
    """0.7-4.0 Hz default band covers 42-240 bpm, comfortably wider than physiological HR range."""
    nyquist = fs / 2.0
    sos = butter(order, [low / nyquist, high / nyquist], btype="bandpass", output="sos")
    return sosfiltfilt(sos, x)


def detect_peaks(x: np.ndarray, fs: float, min_hr_bpm: float = 40, max_hr_bpm: float = 220) -> np.ndarray:
    min_distance = max(1, int(fs * 60.0 / max_hr_bpm))
    peaks, _ = find_peaks(x, distance=min_distance, prominence=0.5 * np.std(x))
    return peaks


def rr_intervals_ms(peak_idx: np.ndarray, fs: float) -> np.ndarray:
    return np.diff(peak_idx) / fs * 1000.0
