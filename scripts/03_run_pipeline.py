"""Builds the manifest, runs the feature-extraction pipeline, applies labeling, and writes
data/processed/features.csv (+ features_all.csv including unlabeled/failed rows)."""
import logging
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from stresspipe.config import load_config
from stresspipe.datasets.manifest import build_manifest
from stresspipe.datasets.ubfc_phys import discover
from stresspipe.labeling import get_strategy
from stresspipe.pipeline import run_pipeline
from stresspipe.quality import add_hr_range_flag

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")


def main():
    cfg = load_config()

    print(f"Discovering manifest from {cfg.paths.raw_dir} ...")
    manifest_path = Path(cfg.paths.processed_dir) / "manifest.csv"
    manifest = build_manifest(cfg.paths.raw_dir, cfg.paths.interim_dir, str(manifest_path), discover)
    print(f"Found {len(manifest)} video rows across {manifest.subject_id.nunique()} subject(s) "
          f"(including any preserved entries for subjects whose raw video was deleted post-validation)")
    if manifest["notes"].str.len().gt(0).any():
        print("Notes on some rows:")
        print(manifest.loc[manifest["notes"].str.len() > 0, ["subject_id", "task", "notes"]])

    print("\nRunning feature extraction pipeline (this is the slow part)...")
    features_all = run_pipeline(manifest, cfg)
    print(f"Produced {len(features_all)} window-level rows")

    # Ground-truth-free quality flag (ok on subjects without contact ground truth too) --
    # weaker signal than the ground-truth-based subject_trust_summary in
    # 04_validate_rppg.py, treat as "worth a second look" not hard exclusion.
    features_all = add_hr_range_flag(features_all)

    strategy = get_strategy(cfg.labeling.strategy, split_method=cfg.labeling.split_method)
    labeled = strategy.assign(features_all)

    out_dir = Path(cfg.paths.processed_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    labeled.to_csv(out_dir / "features_all.csv", index=False)
    labeled.loc[labeled.has_label].to_csv(out_dir / "features.csv", index=False)

    print(f"\nWrote {out_dir / 'features_all.csv'} ({len(labeled)} rows)")
    print(f"Wrote {out_dir / 'features.csv'} ({labeled.has_label.sum()} labeled rows)")
    print("\nLabel distribution:")
    print(labeled.loc[labeled.has_label, "label"].value_counts())


if __name__ == "__main__":
    main()
