import pandas as pd

from stresspipe.labeling import TaskBasedLabeling, SelfReportSplitLabeling, RELAXED, MODERATE, HIGH


def _manifest(rows):
    return pd.DataFrame(rows)


def test_task_based_labeling():
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1"},
        {"subject_id": "s1", "task": "T2"},
        {"subject_id": "s1", "task": "T3"},
    ])
    out = TaskBasedLabeling().assign(manifest)
    assert list(out["label"]) == [RELAXED, MODERATE, HIGH]
    assert out["has_label"].all()


def test_self_report_split_median():
    # 4 subjects x T2/T3, self-report deltas: -1, 0, 1, 2 -> median split around 0.5
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": 2.0, "self_report_post": 1.0},
        {"subject_id": "s1", "task": "T2", "self_report_pre": 2.0, "self_report_post": 1.0},
        {"subject_id": "s2", "task": "T1", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s2", "task": "T2", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s3", "task": "T1", "self_report_pre": 2.0, "self_report_post": 3.0},
        {"subject_id": "s3", "task": "T2", "self_report_pre": 2.0, "self_report_post": 3.0},
        {"subject_id": "s4", "task": "T1", "self_report_pre": 2.0, "self_report_post": 4.0},
        {"subject_id": "s4", "task": "T2", "self_report_pre": 2.0, "self_report_post": 4.0},
    ])
    out = SelfReportSplitLabeling(split_method="median").assign(manifest)

    t1_labels = out.loc[out.task == "T1", "label"]
    assert (t1_labels == RELAXED).all()

    t2 = out.loc[out.task == "T2"].set_index("subject_id")
    assert t2.loc["s1", "label"] == MODERATE  # delta -1, below median
    assert t2.loc["s4", "label"] == HIGH      # delta +2, above median
    assert out["has_label"].all()


def test_self_report_split_falls_back_when_no_scores():
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": None, "self_report_post": None},
        {"subject_id": "s1", "task": "T2", "self_report_pre": None, "self_report_post": None},
        {"subject_id": "s1", "task": "T3", "self_report_pre": None, "self_report_post": None},
    ])
    out = SelfReportSplitLabeling().assign(manifest)
    assert list(out["label"]) == [RELAXED, MODERATE, HIGH]
