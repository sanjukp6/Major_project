import pandas as pd

from stresspipe.quality import add_hr_range_flag, subject_trust_summary


def test_subject_trust_summary_flags_consistently_bad_subject():
    rows = []
    # s_good: all windows within 2bpm of ground truth
    for i in range(5):
        rows.append({"subject_id": "s_good", "our_hr_bpm": 80 + i, "gt_hr_bpm": 79 + i})
    # s_bad: every window off by >10bpm
    for i in range(5):
        rows.append({"subject_id": "s_bad", "our_hr_bpm": 100 + i, "gt_hr_bpm": 75 + i})

    summary = subject_trust_summary(pd.DataFrame(rows))
    good = summary.set_index("subject_id").loc["s_good"]
    bad = summary.set_index("subject_id").loc["s_bad"]

    assert good.trusted
    assert good.bad_window_fraction == 0.0
    assert not bad.trusted
    assert bad.bad_window_fraction == 1.0


def test_subject_trust_summary_partial_bad_fraction():
    rows = [
        {"subject_id": "s1", "our_hr_bpm": 80, "gt_hr_bpm": 79},   # good
        {"subject_id": "s1", "our_hr_bpm": 80, "gt_hr_bpm": 79},   # good
        {"subject_id": "s1", "our_hr_bpm": 100, "gt_hr_bpm": 75},  # bad
    ]
    summary = subject_trust_summary(pd.DataFrame(rows), bad_fraction_threshold=0.5)
    row = summary.set_index("subject_id").loc["s1"]
    assert abs(row.bad_window_fraction - 1 / 3) < 1e-9
    assert row.trusted  # 1/3 <= 0.5 threshold


def test_hr_range_flag_within_video():
    rows = [
        {"dataset": "d", "subject_id": "s1", "task": "T1", "window_idx": 0, "mean_hr_bpm": 80},
        {"dataset": "d", "subject_id": "s1", "task": "T1", "window_idx": 1, "mean_hr_bpm": 82},
        {"dataset": "d", "subject_id": "s1", "task": "T1", "window_idx": 2, "mean_hr_bpm": 105},  # +25 range
        {"dataset": "d", "subject_id": "s2", "task": "T1", "window_idx": 0, "mean_hr_bpm": 70},
        {"dataset": "d", "subject_id": "s2", "task": "T1", "window_idx": 1, "mean_hr_bpm": 72},  # +2 range
    ]
    out = add_hr_range_flag(pd.DataFrame(rows), threshold_bpm=15.0)
    s1_flag = out.loc[out.subject_id == "s1", "hr_range_flag"]
    s2_flag = out.loc[out.subject_id == "s2", "hr_range_flag"]
    assert s1_flag.all()
    assert not s2_flag.any()
