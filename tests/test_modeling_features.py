from types import SimpleNamespace

import pandas as pd
import pytest

from stresspipe.modeling.features import (
    LABEL_ORDER,
    LEAKAGE_COLUMNS,
    MODEL_FEATURES,
    get_feature_label_arrays,
    resolve_feature_cols,
    select_features,
    to_baseline_relative,
)


def _fake_features_row(**overrides) -> dict:
    row = dict(
        dataset="ubfc_phys", subject_id="s1", task="T1", window_idx=0,
        window_start_sec=0.0, window_end_sec=60.0, video_path="x.avi", fps=30.0,
        self_report_pre=1.0, self_report_post=2.0,
        blink_count=6, blink_rate_per_min=6.0, ear_mean=0.25, ear_std=0.07, ear_min=0.01,
        frac_frames_face_detected=1.0, mean_hr_bpm=75.0, sdnn_ms=50.0, rmssd_ms=40.0,
        pnn50_pct=20.0, lf_power=100.0, hf_power=200.0, lf_hf_ratio=0.5,
        hrv_freq_domain_reliable=False, n_peaks_detected=75, hr_range_bpm=5.0,
        hr_range_flag=False, label="Relaxed", has_label=True,
    )
    row.update(overrides)
    return row


def test_model_features_excludes_leakage_columns():
    assert not (set(LEAKAGE_COLUMNS) & set(MODEL_FEATURES))


def test_model_features_excludes_identifiers_and_label():
    excluded = {"dataset", "subject_id", "task", "window_idx", "window_start_sec",
                "window_end_sec", "video_path", "fps", "label", "has_label"}
    assert not (excluded & set(MODEL_FEATURES))


def test_model_features_excludes_constant_and_qc_columns():
    excluded = {"hrv_freq_domain_reliable", "hr_range_bpm", "hr_range_flag",
                "frac_frames_face_detected", "n_peaks_detected"}
    assert not (excluded & set(MODEL_FEATURES))


def test_model_features_excludes_redundant_blink_count():
    assert "blink_count" not in MODEL_FEATURES
    assert "blink_rate_per_min" in MODEL_FEATURES


def test_select_features_raises_on_missing_column():
    df = pd.DataFrame([_fake_features_row()]).drop(columns=["mean_hr_bpm"])
    with pytest.raises(ValueError, match="mean_hr_bpm"):
        select_features(df)


def test_select_features_raises_on_nan():
    row = _fake_features_row()
    row["sdnn_ms"] = float("nan")
    df = pd.DataFrame([row])
    with pytest.raises(ValueError, match="sdnn_ms"):
        select_features(df)


def test_get_feature_label_arrays_shapes_and_encoding():
    df = pd.DataFrame([
        _fake_features_row(subject_id="s1", label="Relaxed"),
        _fake_features_row(subject_id="s1", label="Moderate"),
        _fake_features_row(subject_id="s2", label="High"),
    ])
    X, y, groups = get_feature_label_arrays(df)
    assert X.shape == (3, len(MODEL_FEATURES))
    assert list(y) == [LABEL_ORDER.index("Relaxed"), LABEL_ORDER.index("Moderate"),
                        LABEL_ORDER.index("High")]
    assert list(groups) == ["s1", "s1", "s2"]


def test_resolve_feature_cols_defaults_to_model_features_when_null():
    # Regression test: config.yaml documents modeling.features as "null = use
    # MODEL_FEATURES default", but nothing ever read it -- setting it silently did nothing.
    cfg = SimpleNamespace(modeling=SimpleNamespace(features=None))
    assert resolve_feature_cols(cfg) == MODEL_FEATURES


def test_resolve_feature_cols_honors_explicit_override():
    custom = ["mean_hr_bpm", "ear_mean"]
    cfg = SimpleNamespace(modeling=SimpleNamespace(features=custom))
    assert resolve_feature_cols(cfg) == custom


def test_to_baseline_relative_subtracts_subjects_own_t1_mean():
    # s1's T1 mean_hr_bpm is (70+80)/2=75 -- its T2 row (90) should become 90-75=15.
    df = pd.DataFrame([
        {"subject_id": "s1", "task": "T1", "mean_hr_bpm": 70.0, "ear_mean": 0.25},
        {"subject_id": "s1", "task": "T1", "mean_hr_bpm": 80.0, "ear_mean": 0.25},
        {"subject_id": "s1", "task": "T2", "mean_hr_bpm": 90.0, "ear_mean": 0.30},
    ])
    out = to_baseline_relative(df, feature_cols=["mean_hr_bpm", "ear_mean"])
    t2_row = out.loc[out.task == "T2"].iloc[0]
    assert t2_row["mean_hr_bpm"] == pytest.approx(15.0)
    assert t2_row["ear_mean"] == pytest.approx(0.05)


def test_to_baseline_relative_is_independent_per_subject():
    # s2's own (very different) baseline must not leak into s1's transformed rows.
    df = pd.DataFrame([
        {"subject_id": "s1", "task": "T1", "mean_hr_bpm": 70.0},
        {"subject_id": "s1", "task": "T2", "mean_hr_bpm": 90.0},
        {"subject_id": "s2", "task": "T1", "mean_hr_bpm": 130.0},
        {"subject_id": "s2", "task": "T2", "mean_hr_bpm": 90.0},
    ])
    out = to_baseline_relative(df, feature_cols=["mean_hr_bpm"])
    by_subj_task = out.set_index(["subject_id", "task"])["mean_hr_bpm"]
    assert by_subj_task[("s1", "T2")] == pytest.approx(20.0)   # 90-70
    assert by_subj_task[("s2", "T2")] == pytest.approx(-40.0)  # 90-130, opposite sign


def test_to_baseline_relative_raises_when_subject_has_no_baseline_task_rows():
    df = pd.DataFrame([
        {"subject_id": "s1", "task": "T2", "mean_hr_bpm": 90.0},  # no T1 row for s1
    ])
    with pytest.raises(ValueError, match="s1"):
        to_baseline_relative(df, feature_cols=["mean_hr_bpm"])
