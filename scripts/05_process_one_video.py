"""Processes exactly one subject+task video in an isolated process invocation.

Exists because this machine has only ~7GB RAM total; MediaPipe's native FaceLandmarker
appears to leak memory across repeated create/destroy cycles within one long-running
process, and after ~25-30 videos in a single `python scripts/03_run_pipeline.py` run this
caused real OOM failures (some silent -- see pipeline.py's IncompleteTraceError guard).
Running one video per fresh process guarantees the OS fully reclaims memory between videos.

Usage:
    python 05_process_one_video.py s9 T1
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from stresspipe.config import load_config
from stresspipe.datasets.ubfc_phys import discover
from stresspipe.pipeline import process_video_row


def main():
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(1)
    subject_id, task = sys.argv[1], sys.argv[2]

    cfg = load_config()
    manifest = discover(cfg.paths.raw_dir)
    matches = manifest[(manifest.subject_id == subject_id) & (manifest.task == task)]
    if len(matches) == 0:
        print(f"No manifest row found for {subject_id}/{task}")
        sys.exit(1)

    row = matches.iloc[0]
    rows = process_video_row(row, cfg)
    print(f"{subject_id}/{task}: {len(rows)} windows produced (trace now cached)")


if __name__ == "__main__":
    main()
