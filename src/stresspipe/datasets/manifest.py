"""Persists the dataset manifest across runs so subjects whose raw video has been
deleted (after processing+validation, to save disk -- see PLAN.md's raw-video-retention
policy) don't silently vanish from the pipeline. Fresh discovery always wins for subjects
whose raw video is still present; for everyone else, the last-known manifest row is kept
as long as their cached trace is still complete -- which is exactly the guarantee that
makes deleting raw video safe in the first place.

This was added after deleting raw video for 8 subjects caused `discover()` to silently
drop them from features.csv (165 rows -> 45 rows) on the very next pipeline run, since
discovery scans data/raw/ for video files. Caught immediately by comparing against the
git-committed baseline; see the commit that introduced this module for the writeup.
"""
from pathlib import Path
from typing import Callable

import pandas as pd

from stresspipe.datasets.base import MANIFEST_COLUMNS


def build_manifest(raw_dir: str, interim_dir: str, manifest_path: str,
                    discover_fn: Callable[[str], pd.DataFrame]) -> pd.DataFrame:
    fresh = discover_fn(raw_dir)

    path = Path(manifest_path)
    old = pd.read_csv(path) if path.exists() else pd.DataFrame(columns=MANIFEST_COLUMNS)

    fresh_keys = set(zip(fresh.dataset, fresh.subject_id, fresh.task)) if len(fresh) else set()

    preserved = []
    for _, row in old.iterrows():
        if (row.dataset, row.subject_id, row.task) in fresh_keys:
            continue  # fresh discovery wins, don't duplicate
        trace_path = Path(interim_dir) / row.dataset / f"{row.subject_id}_{row.task}_trace.parquet"
        if not trace_path.exists():
            continue  # no trace and no raw video -- nothing we can do, drop it
        try:
            trace_len = len(pd.read_parquet(trace_path, columns=["frame_idx"]))
        except Exception:  # noqa: BLE001 - a corrupt preserved trace just means we can't preserve this row
            continue
        if trace_len < 0.98 * row.n_frames:
            continue
        row = row.copy()
        note = str(row.notes) if pd.notna(row.notes) else ""
        row["notes"] = (note + " | raw video deleted post-validation, using preserved manifest entry").strip(" |")
        preserved.append(row)

    combined = pd.concat([fresh, pd.DataFrame(preserved)], ignore_index=True) if preserved else fresh
    path.parent.mkdir(parents=True, exist_ok=True)
    combined.to_csv(path, index=False)
    return combined
