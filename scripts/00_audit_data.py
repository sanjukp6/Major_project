"""
Phase 0 data audit for UBFC-Phys.

Disk-safe by design: given a subject .zip (e.g. s1.zip, ~14-17GB), this reads the zip's
file list WITHOUT bulk-extracting it, then for each video entry extracts just that one
file to a scratch folder, probes it, and deletes it before moving to the next. Peak extra
disk usage is roughly "one video" (a few GB), not "the whole subject" -- important on a
machine with limited free space.

Small files (csv/txt/xlsx/json -- ground truth signals, self-report scores) are extracted
and kept, since they're tiny.

Usage:
    python 00_audit_data.py path/to/s1.zip [path/to/s2.zip ...]
    python 00_audit_data.py path/to/some_dir_of_zips/
"""
import json
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

import cv2
import pandas as pd

VIDEO_EXTS = {".avi", ".mp4", ".mov", ".mkv"}
DATA_EXTS = {".csv", ".txt", ".xlsx", ".xls", ".json"}

SCRATCH_DIR = Path("data/interim/_audit_scratch")
KEEP_DIR = Path("data/interim/_audit_small_files")


def probe_video(path: Path) -> dict:
    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        return {"ok": False, "error": "could not open"}
    fps = cap.get(cv2.CAP_PROP_FPS)
    n_frames = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
    height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    cap.release()
    ok = bool(fps and fps > 0 and n_frames > 0)
    duration = (n_frames / fps) if ok else None
    return {
        "ok": ok, "fps": fps, "n_frames": n_frames,
        "width": width, "height": height, "duration_sec": duration,
    }


def preview_data_file(path: Path, max_rows: int = 3) -> dict:
    try:
        suffix = path.suffix.lower()
        if suffix == ".csv":
            df = pd.read_csv(path, nrows=max_rows)
            return {"ok": True, "columns": list(df.columns), "preview": df.to_dict(orient="records")}
        if suffix in (".xlsx", ".xls"):
            df = pd.read_excel(path, nrows=max_rows)
            return {"ok": True, "columns": list(df.columns), "preview": df.to_dict(orient="records")}
        if suffix == ".json":
            with open(path) as f:
                data = json.load(f)
            return {"ok": True, "preview": str(data)[:500]}
        with open(path) as f:
            lines = [next(f, "") for _ in range(max_rows)]
        return {"ok": True, "preview": lines}
    except Exception as e:  # noqa: BLE001 - audit must never crash on one bad file
        return {"ok": False, "error": str(e)}


def audit_zip(zip_path: Path) -> dict:
    SCRATCH_DIR.mkdir(parents=True, exist_ok=True)
    KEEP_DIR.mkdir(parents=True, exist_ok=True)

    print(f"\n{'=' * 70}\n=== AUDIT: {zip_path} ({zip_path.stat().st_size / 1e9:.2f} GB) ===\n{'=' * 70}")

    with zipfile.ZipFile(zip_path) as zf:
        entries = [i for i in zf.infolist() if not i.is_dir()]
        print(f"Total entries in zip: {len(entries)}")

        print("\n--- Full entry list (name + uncompressed size) ---")
        for info in entries:
            print(f"  {info.filename}   {info.file_size / 1e9:.3f} GB")

        video_entries = [i for i in entries if Path(i.filename).suffix.lower() in VIDEO_EXTS]
        data_entries = [i for i in entries if Path(i.filename).suffix.lower() in DATA_EXTS]
        other_entries = [i for i in entries if i not in video_entries and i not in data_entries]

        print(f"\nVideo entries: {len(video_entries)} | Data entries: {len(data_entries)} | Other: {len(other_entries)}")
        if other_entries:
            print("Other (unrecognized extension) entries:")
            for i in other_entries[:20]:
                print(f"  {i.filename}")

        print("\n--- Probing videos one at a time (extract -> probe -> delete) ---")
        video_rows = []
        for info in video_entries:
            out_path = SCRATCH_DIR / Path(info.filename).name
            zf.extract(info, path=SCRATCH_DIR)
            extracted_path = SCRATCH_DIR / info.filename
            result = probe_video(extracted_path)
            video_rows.append({"entry": info.filename, **result})
            if result["ok"]:
                print(
                    f"[OK]     {info.filename}  fps={result['fps']:.2f}  "
                    f"frames={result['n_frames']}  {result['width']}x{result['height']}  "
                    f"duration={result['duration_sec']:.1f}s"
                )
            else:
                print(f"[FAILED] {info.filename}: {result.get('error')}")
            # clean up this one video (and any empty parent dirs it created) before the next
            try:
                extracted_path.unlink(missing_ok=True)
            except Exception as e:  # noqa: BLE001
                print(f"  (warning: could not delete scratch file: {e})")

        print("\n--- Extracting + previewing small data files (kept on disk, they're tiny) ---")
        for info in data_entries:
            zf.extract(info, path=KEEP_DIR)
            kept_path = KEEP_DIR / info.filename
            preview = preview_data_file(kept_path)
            print(f"\n{info.filename} ({info.file_size / 1e6:.2f} MB):")
            if preview["ok"]:
                print(f"  {preview.get('columns', preview.get('preview'))}")
            else:
                print(f"  FAILED to parse: {preview['error']}")

    return {
        "zip": str(zip_path),
        "n_entries": len(entries),
        "n_videos": len(video_entries),
        "n_data_files": len(data_entries),
        "n_other": len(other_entries),
        "videos": video_rows,
    }


def audit_loose_files(directory: Path) -> list[dict]:
    """UBFC-Phys ground-truth (bvp/eda) and self-report files are downloaded as standalone
    files next to the subject zip, not bundled inside it. Check for them here."""
    loose = sorted(f for f in directory.iterdir() if f.is_file() and f.suffix.lower() in DATA_EXTS)
    if not loose:
        return []
    print(f"\n{'=' * 70}\n=== LOOSE DATA FILES in {directory} ===\n{'=' * 70}")
    rows = []
    for f in loose:
        preview = preview_data_file(f)
        print(f"\n{f.name} ({f.stat().st_size / 1e3:.1f} KB):")
        if preview["ok"]:
            print(f"  {preview.get('columns', preview.get('preview'))}")
        else:
            print(f"  FAILED to parse: {preview['error']}")
        rows.append({"file": f.name, **preview})
    return rows


def main(paths: list[str]) -> None:
    zip_paths: list[Path] = []
    for p in paths:
        pth = Path(p)
        if pth.is_dir():
            zip_paths.extend(sorted(pth.glob("*.zip")))
        elif pth.suffix.lower() == ".zip":
            zip_paths.append(pth)
        else:
            print(f"Skipping non-zip path: {pth}")

    if not zip_paths:
        print("No .zip files found to audit. Pass a path to a subject zip or a folder of zips.")
        sys.exit(1)

    summaries = [audit_zip(z) for z in zip_paths]

    loose_summaries = {}
    for directory in {z.parent for z in zip_paths}:
        rows = audit_loose_files(directory)
        if rows:
            loose_summaries[str(directory)] = rows

    out_path = Path("data/interim/audit_summary.json")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with open(out_path, "w") as f:
        json.dump({"zips": summaries, "loose_files": loose_summaries}, f, indent=2, default=str)
    print(f"\nSaved machine-readable summary to {out_path}")
    print(f"(scratch video files were deleted as they went; small data files kept under {KEEP_DIR})")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)
    main(sys.argv[1:])
