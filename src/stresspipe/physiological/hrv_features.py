"""HRV feature computation from an RR-interval series. Hand-rolled (not a black-box library)
so the formulas are defensible in the project report and short-window edge cases (NaN policy,
resampling before Welch) are fully controlled."""
import numpy as np
from scipy.interpolate import CubicSpline
from scipy.signal import welch

MIN_PEAKS_FOR_HRV = 3


def _empty_hrv(n_peaks: int) -> dict:
    return dict(
        mean_hr_bpm=np.nan, sdnn_ms=np.nan, rmssd_ms=np.nan, pnn50_pct=np.nan,
        lf_power=np.nan, hf_power=np.nan, lf_hf_ratio=np.nan,
        hrv_freq_domain_reliable=False, n_peaks_detected=n_peaks,
    )


def compute_hrv_manual(rr_ms: np.ndarray, window_sec: float) -> dict:
    """rr_ms: RR intervals in milliseconds (i.e. len(peaks)-1 values)."""
    n_peaks = len(rr_ms) + 1
    if len(rr_ms) < MIN_PEAKS_FOR_HRV - 1:
        return _empty_hrv(n_peaks)

    mean_hr = 60000.0 / np.mean(rr_ms)
    sdnn = float(np.std(rr_ms, ddof=1)) if len(rr_ms) > 1 else np.nan
    diffs = np.diff(rr_ms)
    rmssd = float(np.sqrt(np.mean(diffs ** 2))) if len(diffs) > 0 else np.nan
    pnn50 = float(100.0 * np.mean(np.abs(diffs) > 50)) if len(diffs) > 0 else np.nan

    lf = hf = lf_hf = np.nan
    if len(rr_ms) >= 4:
        try:
            t = np.cumsum(rr_ms) / 1000.0
            t = t - t[0]
            fs_interp = 4.0
            t_uniform = np.arange(0, t[-1], 1.0 / fs_interp)
            if len(t_uniform) >= 8:
                rr_uniform = CubicSpline(t, rr_ms)(t_uniform)
                freqs, psd = welch(rr_uniform - rr_uniform.mean(), fs=fs_interp,
                                    nperseg=min(len(rr_uniform), 256))
                lf_band = (freqs >= 0.04) & (freqs < 0.15)
                hf_band = (freqs >= 0.15) & (freqs < 0.40)
                lf = float(np.trapezoid(psd[lf_band], freqs[lf_band])) if lf_band.any() else np.nan
                hf = float(np.trapezoid(psd[hf_band], freqs[hf_band])) if hf_band.any() else np.nan
                lf_hf = lf / hf if hf and hf > 1e-8 else np.nan
        except Exception:
            pass  # leave lf/hf/lf_hf as NaN; never let HRV frequency-domain noise kill the row

    return dict(
        mean_hr_bpm=float(mean_hr), sdnn_ms=sdnn, rmssd_ms=rmssd, pnn50_pct=pnn50,
        lf_power=lf, hf_power=hf, lf_hf_ratio=lf_hf,
        # Task Force (1996) recommends >=5min for stable frequency-domain HRV; our windows
        # are much shorter, so LF/HF here is informative-but-noisy, not this flag = True.
        hrv_freq_domain_reliable=window_sec >= 120,
        n_peaks_detected=n_peaks,
    )
