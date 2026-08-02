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
        if split_method not in ("median", "tertile", "per_subject_relative"):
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
        elif self.split_method == "per_subject_relative":
            self._assign_per_subject_relative(out, scored, delta)
        else:
            scored_delta = delta.loc[scored.index]
            if self.split_method == "median":
                threshold = scored_delta.median()
                out.loc[scored.index, "label"] = np.where(scored_delta <= threshold, MODERATE, HIGH)
            else:  # tertile
                low, high = scored_delta.quantile([1 / 3, 2 / 3])
                if low == high:
                    # Tied quantiles -- plausible whenever a single delta value accounts for
                    # a third or more of the scored rows (common with small-integer/Likert
                    # deltas). pd.cut rejects duplicate bin *edges* outright; nudge to the
                    # next representable float so the top tertile still gets its own bin
                    # instead of crashing. Values exactly at the tie stay Moderate (matches
                    # the median split's <= convention above), values above become High.
                    high = np.nextafter(high, np.inf)
                # ordered=False: two of the three bins share the MODERATE label (bottom two
                # tertiles -> Moderate, top tertile -> High), and pd.cut rejects duplicate
                # labels under its default ordered=True.
                labels = pd.cut(scored_delta, bins=[-np.inf, low, high, np.inf],
                                 labels=[MODERATE, MODERATE, HIGH], ordered=False)
                out.loc[scored.index, "label"] = labels.astype(str)
            # stress rows with no usable delta stay unlabeled (has_label=False below)

        out["has_label"] = out["label"].notna()
        return out

    @staticmethod
    def _assign_per_subject_relative(out: pd.DataFrame, scored: pd.DataFrame,
                                      delta: pd.Series) -> None:
        """Median/tertile compare each row's delta against a threshold computed across ALL
        subjects -- but self-reported anxiety isn't on a shared scale between people (one
        subject's "big" delta is another's "small" one), so a global threshold partly
        measures who over/under-reports rather than which task was more stressful for them.
        This strategy instead compares each subject's own T2 vs T3 delta: whichever is
        higher becomes High, the other Moderate. Requires both deltas present for a
        subject -- with only one there's no valid within-subject comparison to make, so
        that subject's stress-task rows are left unlabeled rather than guessed. Mutates
        `out["label"]` in place for the resolved subjects; ties default T3 (mental
        arithmetic, the dataset's more demanding stress task) to High."""
        scored = scored.copy()
        scored["delta"] = delta.loc[scored.index]
        per_subject_task_delta = scored.groupby(["subject_id", "task"])["delta"].first().unstack()
        if not {"T2", "T3"}.issubset(per_subject_task_delta.columns):
            return  # this cohort has no subject with both T2 and T3 self-report data
        complete = per_subject_task_delta.dropna(subset=["T2", "T3"])

        for subject_id, row in complete.iterrows():
            high_task = "T2" if row["T2"] > row["T3"] else "T3"
            low_task = "T3" if high_task == "T2" else "T2"
            subj_mask = out["subject_id"] == subject_id
            out.loc[subj_mask & (out["task"] == high_task), "label"] = HIGH
            out.loc[subj_mask & (out["task"] == low_task), "label"] = MODERATE


def get_strategy(name: str, **kwargs) -> LabelingStrategy:
    # Explicit per-strategy construction, not blind **kwargs forwarding -- TaskBasedLabeling
    # takes no constructor arguments, so forwarding e.g. split_method= to it unconditionally
    # crashed with a TypeError the moment anyone actually set labeling.strategy: task_based
    # in config.yaml (a real, documented option -- this had zero test coverage since the
    # only test instantiated TaskBasedLabeling() directly, bypassing this function).
    if name == "task_based":
        return TaskBasedLabeling()
    if name == "self_report_split":
        return SelfReportSplitLabeling(**kwargs)
    raise ValueError(f"Unknown labeling strategy: {name}")
