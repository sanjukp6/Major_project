import numpy as np

from stresspipe.physiological.hrv_features import compute_hrv_manual
from stresspipe.physiological.rppg_chrom import chrom_pulse_signal
from stresspipe.physiological.signal_processing import detect_peaks, rr_intervals_ms


def synthetic_rgb_trace(fps: float, duration_sec: float, hr_bpm: float, seed: int = 0) -> np.ndarray:
    """Builds a plausible synthetic (T,3) RGB trace with a known pulse frequency injected
    with CHROM-like relative amplitude/phase across channels, plus noise and a slow drift."""
    rng = np.random.default_rng(seed)
    t = np.arange(0, duration_sec, 1.0 / fps)
    freq = hr_bpm / 60.0

    # Small per-channel phase offsets: different wavelengths penetrate skin to different
    # depths, so the pulse arrives at slightly different phase per channel. This also
    # matters numerically -- an exactly in-phase pulse across channels is indistinguishable
    # from the brightness/motion artifact CHROM is designed to cancel, so a naive same-phase
    # synthetic signal gets nulled out by CHROM's own alpha-tuning step instead of recovered.
    pulse_r = np.sin(2 * np.pi * freq * t)
    pulse_g = np.sin(2 * np.pi * freq * t + np.deg2rad(20))
    pulse_b = np.sin(2 * np.pi * freq * t - np.deg2rad(15))
    drift = 0.02 * np.sin(2 * np.pi * 0.05 * t)
    noise = lambda scale: rng.normal(0, scale, size=t.shape)  # noqa: E731

    # Baseline levels roughly mimic skin RGB, with the pulse contributing a small relative
    # modulation (blood volume changes are subtle), channel weights loosely CHROM-plausible.
    r = 150 + 3.0 * pulse_r + drift * 150 + noise(0.3)
    g = 120 + 2.0 * pulse_g + drift * 120 + noise(0.3)
    b = 100 + 1.0 * pulse_b + drift * 100 + noise(0.3)
    return np.stack([r, g, b], axis=1)


def test_chrom_recovers_known_heart_rate():
    fps = 35.0
    true_hr = 72.0
    rgb = synthetic_rgb_trace(fps, duration_sec=60.0, hr_bpm=true_hr)

    pulse = chrom_pulse_signal(rgb, fps)
    peaks = detect_peaks(pulse, fps)
    rr = rr_intervals_ms(peaks, fps)
    hrv = compute_hrv_manual(rr, window_sec=60.0)

    assert hrv["n_peaks_detected"] >= 3
    assert abs(hrv["mean_hr_bpm"] - true_hr) < 3.0


def test_chrom_recovers_elevated_heart_rate():
    fps = 35.0
    true_hr = 100.0
    rgb = synthetic_rgb_trace(fps, duration_sec=60.0, hr_bpm=true_hr, seed=1)

    pulse = chrom_pulse_signal(rgb, fps)
    peaks = detect_peaks(pulse, fps)
    rr = rr_intervals_ms(peaks, fps)
    hrv = compute_hrv_manual(rr, window_sec=60.0)

    assert abs(hrv["mean_hr_bpm"] - true_hr) < 3.0
