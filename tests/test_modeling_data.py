import pandas as pd

from stresspipe.modeling.data import attach_trust_flag, filter_trusted


def _fake_features(subjects: list[str], rows_per_subject: int = 2) -> pd.DataFrame:
    rows = []
    for s in subjects:
        for i in range(rows_per_subject):
            rows.append({"subject_id": s, "window_idx": i, "label": "Relaxed"})
    return pd.DataFrame(rows)


def _fake_trust_flags(trusted_map: dict[str, bool]) -> pd.DataFrame:
    return pd.DataFrame([{"subject_id": s, "trusted": t} for s, t in trusted_map.items()])


def test_filter_trusted_excludes_flagged_subjects():
    df = _fake_features(["s1", "s2", "s3"])
    trust_flags = _fake_trust_flags({"s1": True, "s2": False, "s3": True})

    filtered = filter_trusted(df, trust_flags, trusted_only=True)
    assert set(filtered.subject_id) == {"s1", "s3"}

    unfiltered = filter_trusted(df, trust_flags, trusted_only=False)
    assert set(unfiltered.subject_id) == {"s1", "s2", "s3"}
    assert len(unfiltered) == len(df)


def test_attach_trust_flag_defaults_true_for_unlisted_subject():
    df = _fake_features(["s1", "s2"])
    trust_flags = _fake_trust_flags({"s1": False})  # s2 absent from trust flags entirely

    merged = attach_trust_flag(df, trust_flags)
    assert merged.set_index("subject_id").loc["s2", "trusted"].all()
    assert not merged.set_index("subject_id").loc["s1", "trusted"].any()
