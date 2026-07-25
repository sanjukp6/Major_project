import pandas as pd

from stresspipe.split import subject_wise_split


def _fake_features(n_subjects: int, rows_per_subject: int = 5) -> pd.DataFrame:
    rows = []
    for i in range(n_subjects):
        for j in range(rows_per_subject):
            rows.append({"dataset": "ubfc_phys", "subject_id": f"s{i}", "has_label": True,
                         "window_idx": j, "label": "Relaxed"})
    return pd.DataFrame(rows)


def test_too_few_subjects_falls_back_to_all_train():
    features = _fake_features(2)
    splits = subject_wise_split(features)
    assert len(splits["train"]) == 10
    assert len(splits["val"]) == 0
    assert len(splits["test"]) == 0


def test_exactly_three_subjects_does_not_crash():
    # regression test: 3 subjects -> train gets ~2, temp gets 1, which previously crashed
    # trying to split 1 subject into two non-empty groups
    features = _fake_features(3)
    splits = subject_wise_split(features)
    total = sum(len(df) for df in splits.values())
    assert total == 15
    assert len(splits["train"]) > 0


def test_no_subject_leakage_across_splits():
    features = _fake_features(10)
    splits = subject_wise_split(features)
    train_subj = set(splits["train"].subject_id)
    val_subj = set(splits["val"].subject_id)
    test_subj = set(splits["test"].subject_id)
    assert not (train_subj & val_subj)
    assert not (train_subj & test_subj)
    assert not (val_subj & test_subj)
    assert len(train_subj) + len(val_subj) + len(test_subj) == 10
