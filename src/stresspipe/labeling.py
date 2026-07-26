"""Stress-label assignment. Strategy pattern so the split rule is isolated and swappable --
the right threshold/approach depends on the real self-report score distribution, which we
only see once real data is in hand."""
from abc import ABC, abstractmethod

import numpy as np
import pandas as pd

RELAXED, MODERATE, HIGH = "Relaxed", "Moderate", "High"


class LabelingStrategy(ABC):
    @abstractmethod
    def assign(self, manifest: pd.DataFrame) -> pd.DataFrame:
        ...


class TaskBasedLabeling(LabelingStrategy):
    """Simplest, always-available rule: T1 -> Relaxed, T2 -> Moderate, T3 -> High.
    No dependency on self-report data, useful as a fallback."""

    def assign(self, manifest: pd.DataFrame) -> pd.DataFrame:
        out = manifest.copy()
        task_to_label = {"T1": RELAXED, "T2": MODERATE, "T3": HIGH}
        out["label"] = out["task"].map(task_to_label)
        out["has_label"] = out["label"].notna()
        return out


class SelfReportSplitLabeling(LabelingStrategy):
    """T1 -> Relaxed always. T2/T3 (stress tasks) -> Moderate vs High, split by each
    subject's self-reported anxiety delta (post - pre), computed at runtime from whatever
    manifest is passed in -- never a hardcoded threshold."""

    def __init__(self, split_method: str = "median"):
        if split_method not in ("median", "tertile"):
            raise ValueError(f"Unknown split_method: {split_method}")
        self.split_method = split_method

    def assign(self, manifest: pd.DataFrame) -> pd.DataFrame:
        out = manifest.copy()
        out["label"] = None
        out.loc[out["task"] == "T1", "label"] = RELAXED

        stress_mask = out["task"].isin(["T2", "T3"])
        delta = out["self_report_post"] - out["self_report_pre"]

        scored = out.loc[stress_mask & delta.notna()]
        if len(scored) == 0:
            # No usable self-report data at all -- fall back to the task-based split for
            # stress rows rather than leaving everything unlabeled.
            out.loc[out["task"] == "T2", "label"] = MODERATE
            out.loc[out["task"] == "T3", "label"] = HIGH
        else:
            scored_delta = delta.loc[scored.index]
            if self.split_method == "median":
                threshold = scored_delta.median()
                out.loc[scored.index, "label"] = np.where(scored_delta <= threshold, MODERATE, HIGH)
            else:  # tertile
                low, high = scored_delta.quantile([1 / 3, 2 / 3])
                # ordered=False: two of the three bins share the MODERATE label (bottom two
                # tertiles -> Moderate, top tertile -> High), and pd.cut rejects duplicate
                # labels under its default ordered=True.
                labels = pd.cut(scored_delta, bins=[-np.inf, low, high, np.inf],
                                 labels=[MODERATE, MODERATE, HIGH], ordered=False)
                out.loc[scored.index, "label"] = labels.astype(str)
            # stress rows with no usable delta stay unlabeled (has_label=False below)

        out["has_label"] = out["label"].notna()
        return out


def get_strategy(name: str, **kwargs) -> LabelingStrategy:
    strategies = {"task_based": TaskBasedLabeling, "self_report_split": SelfReportSplitLabeling}
    if name not in strategies:
        raise ValueError(f"Unknown labeling strategy: {name}")
    return strategies[name](**kwargs)
