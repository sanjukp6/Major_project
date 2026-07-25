import numpy as np

from stresspipe.physiological.hrv_features import compute_hrv_manual


def test_hrv_manual_matches_hand_computed_values():
    # 5 RR intervals -> 4 diffs, hand-computed SDNN/RMSSD/pNN50 below
    rr_ms = np.array([800.0, 820.0, 780.0, 900.0, 810.0])
    hrv = compute_hrv_manual(rr_ms, window_sec=60.0)

    expected_sdnn = np.std(rr_ms, ddof=1)
    diffs = np.diff(rr_ms)
    expected_rmssd = np.sqrt(np.mean(diffs ** 2))
    expected_pnn50 = 100.0 * np.mean(np.abs(diffs) > 50)

    assert hrv["sdnn_ms"] == expected_sdnn
    assert hrv["rmssd_ms"] == expected_rmssd
    assert hrv["pnn50_pct"] == expected_pnn50
    assert hrv["mean_hr_bpm"] == 60000.0 / np.mean(rr_ms)
    assert hrv["n_peaks_detected"] == 6


def test_hrv_manual_handles_too_few_peaks():
    hrv = compute_hrv_manual(np.array([]), window_sec=60.0)
    assert np.isnan(hrv["mean_hr_bpm"])
    assert hrv["n_peaks_detected"] == 1
    assert hrv["hrv_freq_domain_reliable"] is False


def test_hrv_freq_domain_reliable_flag():
    rr_ms = np.array([800.0] * 20)
    assert compute_hrv_manual(rr_ms, window_sec=60.0)["hrv_freq_domain_reliable"] is False
    assert compute_hrv_manual(rr_ms, window_sec=150.0)["hrv_freq_domain_reliable"] is True
