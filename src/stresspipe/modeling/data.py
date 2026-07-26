"""IO/filtering helpers for Phase 2 modeling: loading features/splits/trust flags, and
applying the flagged-subjects ablation filter."""
from pathlib import Path

import pandas as pd

from stresspipe.config import Config


def load_labeled_features(cfg: Config) -> pd.DataFrame:
    return pd.read_csv(Path(cfg.paths.processed_dir) / "features.csv")


def load_split(cfg: Config, name: str) -> pd.DataFrame:
    return pd.read_csv(Path(cfg.paths.processed_dir) / "splits" / f"{name}.csv")


def load_trust_flags(cfg: Config) -> pd.DataFrame:
    return pd.read_csv(cfg.modeling.ablation.trust_flags_path)


def attach_trust_flag(df: pd.DataFrame, trust_flags: pd.DataFrame) -> pd.DataFrame:
    """A subject absent from trust_flags defaults to trusted=True -- fail-open, since
    absence of evidence (e.g. no ground truth available) isn't evidence of distrust."""
    merged = df.merge(trust_flags[["subject_id", "trusted"]], on="subject_id", how="left")
    merged["trusted"] = merged["trusted"].fillna(True)
    return merged


def filter_trusted(df: pd.DataFrame, trust_flags: pd.DataFrame, trusted_only: bool) -> pd.DataFrame:
    if not trusted_only:
        return df
    merged = attach_trust_flag(df, trust_flags)
    return merged.loc[merged["trusted"]].drop(columns=["trusted"])
