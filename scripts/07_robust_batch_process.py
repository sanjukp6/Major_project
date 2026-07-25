"""Self-managing batch processor: finds every (subject, task) in the manifest that doesn't
yet have a complete cached trace, and processes each one in its own subprocess (required --
see PLAN.md's memory-pressure writeup), automatically waiting for memory headroom and
retrying failures, instead of a human checking memory before each video by hand.

Usage:
    python 07_robust_batch_process.py              # process everything missing
    python 07_robust_batch_process.py s11 s12 s13  # restrict to specific subjects

Safe to re-run / interrupt and resume at any point: already-complete traces are skipped
(same cache-validation logic as get_or_compute_trace), so a partial run just picks up
where it left off.
"""
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from stresspipe.config import load_config
from stresspipe.datasets.ubfc_phys import discover
from stresspipe.memory_utils import get_memory_status

MIN_SAFE_AVAIL_GB = 1.5       # below this, wait before attempting
MAX_MEMORY_WAIT_SECONDS = 300  # give up waiting and just try anyway after this long
MEMORY_POLL_INTERVAL_SECONDS = 20
MAX_RETRIES_PER_VIDEO = 4
RETRY_PAUSE_SECONDS = 15

PYTHON = str(Path(__file__).resolve().parents[1] / ".venv" / "Scripts" / "python.exe")
PROCESS_ONE_SCRIPT = str(Path(__file__).resolve().parent / "05_process_one_video.py")


def trace_is_complete(interim_dir: Path, subject_id: str, task: str, expected_n_frames: int) -> bool:
    import pandas as pd
    cache_path = interim_dir / "ubfc_phys" / f"{subject_id}_{task}_trace.parquet"
    if not cache_path.exists():
        return False
    try:
        trace = pd.read_parquet(cache_path)
    except Exception:  # noqa: BLE001 - a corrupt file counts as incomplete, reprocess it
        return False
    return len(trace) >= 0.98 * expected_n_frames


def wait_for_memory() -> None:
    waited = 0
    while waited < MAX_MEMORY_WAIT_SECONDS:
        status = get_memory_status()
        if status["avail_commit_gb"] >= MIN_SAFE_AVAIL_GB:
            return
        print(f"  memory tight ({status['avail_commit_gb']:.2f}GB avail, "
              f"{status['percent_used']}% used) -- waiting {MEMORY_POLL_INTERVAL_SECONDS}s...")
        time.sleep(MEMORY_POLL_INTERVAL_SECONDS)
        waited += MEMORY_POLL_INTERVAL_SECONDS
    print(f"  memory still tight after {MAX_MEMORY_WAIT_SECONDS}s -- attempting anyway "
          f"(retry logic will catch a failure)")


def process_video(subject_id: str, task: str) -> bool:
    for attempt in range(1, MAX_RETRIES_PER_VIDEO + 1):
        wait_for_memory()
        status = get_memory_status()
        print(f"  attempt {attempt}/{MAX_RETRIES_PER_VIDEO} "
              f"(avail_commit={status['avail_commit_gb']:.2f}GB)...")
        result = subprocess.run([PYTHON, PROCESS_ONE_SCRIPT, subject_id, task],
                                 capture_output=True, text=True)
        if result.returncode == 0:
            print(f"  SUCCESS: {result.stdout.strip()}")
            return True
        # Print just the last line of the traceback (the actual error), not the full trace
        last_line = result.stderr.strip().splitlines()[-1] if result.stderr.strip() else "unknown error"
        print(f"  FAILED (attempt {attempt}): {last_line}")
        if attempt < MAX_RETRIES_PER_VIDEO:
            time.sleep(RETRY_PAUSE_SECONDS)
    return False


def main():
    cfg = load_config()
    manifest = discover(cfg.paths.raw_dir)

    restrict_subjects = set(sys.argv[1:]) if len(sys.argv) > 1 else None
    if restrict_subjects:
        manifest = manifest[manifest.subject_id.isin(restrict_subjects)]

    interim_dir = Path(cfg.paths.interim_dir)
    todo = [row for _, row in manifest.iterrows()
            if not trace_is_complete(interim_dir, row.subject_id, row.task, row.n_frames)]

    print(f"{len(manifest)} videos in scope, {len(todo)} need processing "
          f"({len(manifest) - len(todo)} already complete)")

    succeeded, failed = [], []
    for i, row in enumerate(todo, 1):
        print(f"\n[{i}/{len(todo)}] {row.subject_id}/{row.task}")
        if process_video(row.subject_id, row.task):
            succeeded.append(f"{row.subject_id}/{row.task}")
        else:
            failed.append(f"{row.subject_id}/{row.task}")
            print(f"  GIVING UP after {MAX_RETRIES_PER_VIDEO} attempts -- flagged for manual attention")

    print(f"\n{'=' * 60}")
    print(f"Done: {len(succeeded)} succeeded, {len(failed)} failed after retries")
    if failed:
        print(f"NEEDS MANUAL ATTENTION: {failed}")
        sys.exit(1)


if __name__ == "__main__":
    main()
