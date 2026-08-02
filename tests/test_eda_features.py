import numpy as np
import pytest

from stresspipe.physiological.eda_features import compute_eda_features, decompose_tonic_phasic

FS = 4.0


def _synthetic_eda(duration_sec: float, n_scrs: int, scr_amplitude: float = 0.3,
                    tonic_level: float = 1.0, tonic_slope: float = 0.0, seed: int = 0) -> np.ndarray:
    """Builds a synthetic EDA trace: a linear tonic drift plus a fixed number of SCR bursts
    (exponential-rise/decay pulses, the standard shape) spaced evenly through the window."""
    n = int(FS * duration_sec)
    t = np.arange(n) / FS
    tonic = tonic_level + tonic_slope * t

    phasic = np.zeros(n)
    if n_scrs > 0:
        rng = np.random.RandomState(seed)
        onset_times = np.linspace(2.0, duration_sec - 2.0, n_scrs)
        for onset in onset_times:
            rise_tau, decay_tau = 0.8, 2.5
            pulse = np.where(
                t >= onset,
                scr_amplitude * (1 - np.exp(-(t - onset) / rise_tau)) * np.exp(-(t - onset) / decay_tau),
                0.0,
            )
            phasic += pulse
        phasic += rng.normal(0, 0.002, size=n)  # tiny sensor noise, well below MIN_SCR_PROMINENCE
    return tonic + phasic


def test_decompose_recovers_tonic_level_for_flat_signal():
    eda = _synthetic_eda(duration_sec=60, n_scrs=0, tonic_level=1.2)
    tonic, phasic = decompose_tonic_phasic(eda, fs=FS)
    assert np.mean(tonic) == pytest.approx(1.2, abs=0.05)
    assert np.std(phasic) < 0.05  # no bursts -- phasic residual should be near-flat


def test_compute_eda_features_counts_known_scr_bursts():
    eda = _synthetic_eda(duration_sec=60, n_scrs=3, scr_amplitude=0.3)
    features = compute_eda_features(eda, fs=FS)
    assert features["scr_count"] == 3
    assert features["scr_amplitude_sum"] > 0.2  # 3 non-trivial bursts, not near-zero noise


def test_compute_eda_features_no_bursts_gives_zero_scr_count():
    eda = _synthetic_eda(duration_sec=60, n_scrs=0)
    features = compute_eda_features(eda, fs=FS)
    assert features["scr_count"] == 0
    assert features["scr_amplitude_sum"] == 0.0


def test_compute_eda_features_recovers_tonic_slope():
    # Rising baseline (slope=0.01 microSiemens/sec) should be picked up in tonic_slope,
    # not confused with phasic bursts.
    eda = _synthetic_eda(duration_sec=120, n_scrs=0, tonic_slope=0.01)
    features = compute_eda_features(eda, fs=FS)
    assert features["tonic_slope"] > 0.005


def test_compute_eda_features_handles_too_short_window():
    eda = np.array([1.0, 1.1])  # well under the 2-second minimum at 4Hz
    features = compute_eda_features(eda, fs=FS)
    assert features["scr_count"] == 0
    assert features["scr_amplitude_sum"] == 0.0
    assert not np.isnan(features["tonic_mean"])


def test_more_stress_scrs_distinguishable_from_fewer():
    # The actual use case: comparing two windows' arousal levels.
    calm = compute_eda_features(_synthetic_eda(60, n_scrs=1, scr_amplitude=0.2), fs=FS)
    stressed = compute_eda_features(_synthetic_eda(60, n_scrs=5, scr_amplitude=0.3, seed=1), fs=FS)
    assert stressed["scr_count"] > calm["scr_count"]
    assert stressed["scr_amplitude_sum"] > calm["scr_amplitude_sum"]
