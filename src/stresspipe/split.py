"""Subject-wise train/val/test split -- splits by subject, never by window, so windows from
the same subject can't leak across splits."""
import pandas as pd
from sklearn.model_selection import train_test_split


def subject_wise_split(features: pd.DataFrame, train_frac: float = 0.7, val_frac: float = 0.15,
                        test_frac: float = 0.15, seed: int = 42) -> dict[str, pd.DataFrame]:
    assert abs(train_frac + val_frac + test_frac - 1.0) < 1e-6

    labeled = features.loc[features.has_label]
    subjects = labeled[["dataset", "subject_id"]].drop_duplicates().reset_index(drop=True)

    if len(subjects) < 3:
        # Too few subjects to split meaningfully yet -- everything goes to train, empty val/test.
        # Caller should treat this as a smoke-test-only state, not a real split.
        return {"train": labeled, "val": labeled.iloc[0:0], "test": labeled.iloc[0:0]}

    train_ids, temp_ids = train_test_split(subjects, train_size=train_frac, random_state=seed)
    if len(temp_ids) < 2:
        # Not enough subjects left to split into two non-empty groups (e.g. exactly 3-4
        # subjects total) -- put the remainder in val and leave test empty rather than crash.
        val_ids, test_ids = temp_ids, temp_ids.iloc[0:0]
    else:
        val_ids, test_ids = train_test_split(temp_ids, train_size=val_frac / (val_frac + test_frac),
                                              random_state=seed)

    def _filter(ids: pd.DataFrame) -> pd.DataFrame:
        keys = set(zip(ids.dataset, ids.subject_id))
        mask = labeled.apply(lambda r: (r.dataset, r.subject_id) in keys, axis=1)
        return labeled.loc[mask]

    splits = {"train": _filter(train_ids), "val": _filter(val_ids), "test": _filter(test_ids)}

    train_subj = set(zip(train_ids.dataset, train_ids.subject_id))
    val_subj = set(zip(val_ids.dataset, val_ids.subject_id))
    test_subj = set(zip(test_ids.dataset, test_ids.subject_id))
    assert not (train_subj & val_subj) and not (train_subj & test_subj) and not (val_subj & test_subj)

    return splits
