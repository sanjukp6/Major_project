"""UBFC-Phys dataset loader. File layout confirmed by the Phase 0 audit of s1.zip:

    <raw_dir>/s<N>/vid_s<N>_T<1|2|3>.avi        -- 1024x1024 @35Hz, 3min per task
    <raw_dir>/s<N>/bvp_s<N>_T<1|2|3>.csv         -- headerless, single-column BVP waveform
    <raw_dir>/s<N>/eda_s<N>_T<1|2|3>.csv         -- headerless, single-column EDA trace
    <raw_dir>/s<N>/info_s<N>.txt                 -- 5 lines: id, sex, group, date, time
    <raw_dir>/s<N>/selfReportedAnx_s<N>.csv      -- headerless, ONE LINE PER TASK (T1,T2,T3
                                                     in order), each "pre,post" for that task

T1 = rest/baseline, T2 = speech task, T3 = mental arithmetic task (Trier Social Stress Test
variant). Confirmed from s1: BVP is 64Hz (11520 rows / 180s), EDA is 4Hz (720/180) --
standard Empatica E4 wristband rates, hardcoded here since the headerless files don't
self-describe sample rate.
"""
import re
from pathlib import Path

import pandas as pd

from stresspipe.datasets.base import empty_row
from stresspipe.video_io import probe_video

VIDEO_PATTERN = re.compile(r"vid_(s\d+)_T(\d)\.avi", re.IGNORECASE)
TASK_ORDER = ["T1", "T2", "T3"]
BVP_FS_HZ = 64.0
EDA_FS_HZ = 4.0


def _read_self_report(path: Path) -> dict[str, tuple[float | None, float | None]]:
    """One row per task (in TASK_ORDER), each row 'pre,post' for that task's anxiety score."""
    try:
        df = pd.read_csv(path, header=None)
    except Exception:
        return {}
    result = {}
    for i, task in enumerate(TASK_ORDER):
        if i >= len(df):
            break
        row = df.iloc[i].values
        pre = float(row[0]) if len(row) >= 1 else None
        post = float(row[1]) if len(row) >= 2 else None
        result[task] = (pre, post)
    return result


def discover(raw_dir: str | Path) -> pd.DataFrame:
    raw_dir = Path(raw_dir)
    rows = []
    self_report_cache: dict[Path, dict] = {}

    for video_path in sorted(raw_dir.rglob("vid_s*_T*.avi")):
        m = VIDEO_PATTERN.match(video_path.name)
        if not m:
            continue
        subject_id, task_num = m.group(1), m.group(2)
        task = f"T{task_num}"
        folder = video_path.parent
        notes = []

        try:
            info = probe_video(video_path)
            fps, duration_sec = info.fps, info.duration_sec
            n_frames, width, height = info.n_frames, info.width, info.height
        except Exception as e:  # noqa: BLE001 - one bad video must not kill discovery of the rest
            fps = duration_sec = n_frames = width = height = None
            notes.append(f"video probe failed: {e}")

        bvp_path = folder / f"bvp_{subject_id}_{task}.csv"
        eda_path = folder / f"eda_{subject_id}_{task}.csv"
        anx_path = folder / f"selfReportedAnx_{subject_id}.csv"

        if bvp_path.exists():
            gt_type, gt_path = "bvp", str(bvp_path)
        else:
            gt_type, gt_path = "none", None
            notes.append("bvp ground-truth file not found")

        eda_path_str = str(eda_path) if eda_path.exists() else None
        if eda_path_str is None:
            notes.append("eda file not found")

        if anx_path.exists():
            if anx_path not in self_report_cache:
                self_report_cache[anx_path] = _read_self_report(anx_path)
            task_scores = self_report_cache[anx_path]
            pre, post = task_scores.get(task, (None, None))
            if pre is None:
                notes.append(f"self-report file present but no row for {task}")
        else:
            pre, post = None, None
            notes.append("self-report file not found")

        rows.append(
            empty_row(
                dataset="ubfc_phys", subject_id=subject_id, task=task, video_path=str(video_path),
                fps=fps, duration_sec=duration_sec, n_frames=n_frames, width=width, height=height,
                gt_signal_type=gt_type, gt_signal_path=gt_path, eda_signal_path=eda_path_str,
                self_report_pre=pre, self_report_post=post,
                notes=" | ".join(notes),
            )
        )

    return pd.DataFrame(rows)
