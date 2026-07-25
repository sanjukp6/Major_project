"""Finds every *.zip sitting directly in data/raw/, extracts each into data/raw/ubfc_phys/,
and deletes the zip immediately after a successful extraction (the zip is 100% redundant
once extracted -- keeping it just doubles disk usage for no reason). Safe to re-run: skips
subjects that are already extracted.
"""
import sys
import zipfile
from pathlib import Path

RAW_DIR = Path("data/raw")
EXTRACT_DIR = RAW_DIR / "ubfc_phys"


def already_extracted(zip_path: Path) -> bool:
    subject_id = zip_path.stem  # "s4.zip" -> "s4"
    return (EXTRACT_DIR / subject_id / f"vid_{subject_id}_T3.avi").exists()


def main():
    zip_paths = sorted(RAW_DIR.glob("*.zip"))
    if not zip_paths:
        print("No zip files found directly in data/raw/.")
        return

    for zip_path in zip_paths:
        if already_extracted(zip_path):
            print(f"{zip_path.name}: already extracted, deleting redundant zip")
            zip_path.unlink()
            continue

        print(f"{zip_path.name}: extracting...")
        try:
            with zipfile.ZipFile(zip_path) as zf:
                zf.extractall(EXTRACT_DIR)
        except Exception as e:  # noqa: BLE001 - one bad zip must not stop the batch
            print(f"  FAILED to extract {zip_path.name}: {e}", file=sys.stderr)
            continue

        if already_extracted(zip_path):
            zip_path.unlink()
            print(f"  done, deleted {zip_path.name}")
        else:
            print(f"  WARNING: extraction finished but expected files not found -- keeping zip for inspection")


if __name__ == "__main__":
    main()
