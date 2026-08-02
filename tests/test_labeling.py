import pandas as pd

from stresspipe.labeling import (
    TaskBasedLabeling, SelfReportSplitLabeling, get_strategy, RELAXED, MODERATE, HIGH,
)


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


def test_get_strategy_task_based_does_not_crash_on_real_call_shape():
    # Regression test: 03_run_pipeline.py always calls
    # get_strategy(cfg.labeling.strategy, split_method=cfg.labeling.split_method) --
    # get_strategy used to forward **kwargs unconditionally, so selecting "task_based"
    # (a real, documented config.yaml option) crashed with TypeError since
    # TaskBasedLabeling takes no constructor arguments. The existing task_based test above
    # bypassed this by instantiating TaskBasedLabeling() directly.
    strategy = get_strategy("task_based", split_method="median")
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1"},
        {"subject_id": "s1", "task": "T2"},
        {"subject_id": "s1", "task": "T3"},
    ])
    out = strategy.assign(manifest)
    assert list(out["label"]) == [RELAXED, MODERATE, HIGH]


def test_get_strategy_self_report_split_forwards_kwargs():
    strategy = get_strategy("self_report_split", split_method="tertile")
    assert isinstance(strategy, SelfReportSplitLabeling)
    assert strategy.split_method == "tertile"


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


def test_self_report_split_tertile_does_not_crash_on_duplicate_bin_labels():
    # Regression test: tertile's [MODERATE, MODERATE, HIGH] bin labels made pd.cut raise
    # ("labels must be unique if ordered=True") on every real run -- this path had zero
    # test coverage until it broke a live rerun. 9 subjects x T2/T3 gives enough spread
    # for distinct tertile cutpoints.
    rows = []
    for i, delta in enumerate([-2, -1, -0.5, 0, 0.5, 1, 1.5, 2, 3]):
        pre = 2.0
        rows.append({"subject_id": f"s{i}", "task": "T1", "self_report_pre": pre, "self_report_post": pre})
        rows.append({"subject_id": f"s{i}", "task": "T2", "self_report_pre": pre, "self_report_post": pre + delta})
    manifest = _manifest(rows)

    out = SelfReportSplitLabeling(split_method="tertile").assign(manifest)

    assert out["has_label"].all()
    t2 = out.loc[out.task == "T2"]
    assert set(t2["label"]) <= {MODERATE, HIGH}
    assert (t2["label"] == HIGH).sum() > 0  # top tertile should produce at least one High


def test_self_report_split_tertile_does_not_crash_on_tied_quantiles():
    # Regression test: the ordered=False fix above only handles duplicate bin *labels*.
    # If the 1/3 and 2/3 quantiles themselves tie (a majority of deltas sharing one value,
    # plausible with small-integer/Likert-style self-report deltas), pd.cut still raises
    # ("Bin edges must be unique") on duplicate bin *edges* -- a second, distinct crash on
    # the same code path, found by an automated audit after the first fix shipped.
    rows = []
    for i, delta in enumerate([0, 1, 1, 1, 1, 1, 1, 2, 3]):  # 1.0 is both the 1/3 and 2/3 quantile
        pre = 2.0
        rows.append({"subject_id": f"s{i}", "task": "T1", "self_report_pre": pre, "self_report_post": pre})
        rows.append({"subject_id": f"s{i}", "task": "T2", "self_report_pre": pre, "self_report_post": pre + delta})
    manifest = _manifest(rows)

    out = SelfReportSplitLabeling(split_method="tertile").assign(manifest)

    assert out["has_label"].all()
    t2 = out.loc[out.task == "T2"]
    assert set(t2["label"]) <= {MODERATE, HIGH}
    assert (t2["label"] == HIGH).sum() > 0  # the two deltas above the tie should be High
    assert (t2["label"] == MODERATE).sum() > 0


def test_self_report_split_per_subject_relative_compares_within_subject():
    # s1: T2 delta 0.1, T3 delta 5.0 -> T3 is the relatively more stressful task for THIS
    # subject even though both are tiny compared to s2's deltas -- a global median/tertile
    # would likely put both of s1's rows in the same bucket (a real, observed effect on the
    # real dataset: e.g. self-report "over-reporters" get all their rows pulled toward
    # High regardless of which task actually shifted them more). Per-subject relative
    # should ignore s2 entirely when labeling s1.
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s1", "task": "T2", "self_report_pre": 2.0, "self_report_post": 2.1},
        {"subject_id": "s1", "task": "T3", "self_report_pre": 2.0, "self_report_post": 7.0},
        {"subject_id": "s2", "task": "T1", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s2", "task": "T2", "self_report_pre": 2.0, "self_report_post": 22.0},
        {"subject_id": "s2", "task": "T3", "self_report_pre": 2.0, "self_report_post": 12.0},
    ])
    out = SelfReportSplitLabeling(split_method="per_subject_relative").assign(manifest)
    by_subj_task = out.set_index(["subject_id", "task"])["label"]

    assert by_subj_task[("s1", "T1")] == RELAXED
    assert by_subj_task[("s1", "T2")] == MODERATE  # smaller delta for s1
    assert by_subj_task[("s1", "T3")] == HIGH      # larger delta for s1
    # s2's own comparison is the mirror image (T2 is s2's bigger delta) -- proves the
    # decision is made per-subject, not against a shared global threshold.
    assert by_subj_task[("s2", "T2")] == HIGH
    assert by_subj_task[("s2", "T3")] == MODERATE
    assert out["has_label"].all()


def test_self_report_split_per_subject_relative_leaves_incomplete_subjects_unlabeled():
    # A subject missing one of T2/T3's self-report score has no valid within-subject
    # comparison to make -- must stay unlabeled rather than guessing (e.g. falling back to
    # a global threshold would silently reintroduce the exact cross-subject contamination
    # this strategy exists to avoid).
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s1", "task": "T2", "self_report_pre": 2.0, "self_report_post": 3.0},
        {"subject_id": "s1", "task": "T3", "self_report_pre": None, "self_report_post": None},
    ])
    out = SelfReportSplitLabeling(split_method="per_subject_relative").assign(manifest)
    by_subj_task = out.set_index(["subject_id", "task"])["label"]

    assert by_subj_task[("s1", "T1")] == RELAXED
    assert pd.isna(by_subj_task[("s1", "T2")])
    assert pd.isna(by_subj_task[("s1", "T3")])
    assert not out.loc[out.task != "T1", "has_label"].any()


def test_self_report_split_per_subject_relative_tie_defaults_t3_to_high():
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": 2.0, "self_report_post": 2.0},
        {"subject_id": "s1", "task": "T2", "self_report_pre": 2.0, "self_report_post": 3.0},
        {"subject_id": "s1", "task": "T3", "self_report_pre": 2.0, "self_report_post": 3.0},
    ])
    out = SelfReportSplitLabeling(split_method="per_subject_relative").assign(manifest)
    by_subj_task = out.set_index(["subject_id", "task"])["label"]
    assert by_subj_task[("s1", "T3")] == HIGH
    assert by_subj_task[("s1", "T2")] == MODERATE


def test_self_report_split_falls_back_when_no_scores():
    manifest = _manifest([
        {"subject_id": "s1", "task": "T1", "self_report_pre": None, "self_report_post": None},
        {"subject_id": "s1", "task": "T2", "self_report_pre": None, "self_report_post": None},
        {"subject_id": "s1", "task": "T3", "self_report_pre": None, "self_report_post": None},
    ])
    out = SelfReportSplitLabeling().assign(manifest)
    assert list(out["label"]) == [RELAXED, MODERATE, HIGH]
