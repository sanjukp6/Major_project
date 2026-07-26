"""Runs the subject-wise train/val/test split on data/processed/features.csv and writes
data/processed/splits/{train,val,test}.csv. Splitting by subject (never by window) prevents
the same person's windows leaking across splits."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import pandas as pd

from stresspipe.config import load_config
from stresspipe.split import subject_wise_split


def main():
    cfg = load_config()
    features = pd.read_csv(Path(cfg.paths.processed_dir) / "features.csv")
    features["has_label"] = True  # every row in features.csv is already labeled

    splits = subject_wise_split(
        features, train_frac=cfg.split.train_frac, val_frac=cfg.split.val_frac,
        test_frac=cfg.split.test_frac, seed=cfg.split.seed,
    )

    out_dir = Path(cfg.paths.processed_dir) / "splits"
    out_dir.mkdir(parents=True, exist_ok=True)
    for name, df in splits.items():
        df.to_csv(out_dir / f"{name}.csv", index=False)
        n_subjects = df[["dataset", "subject_id"]].drop_duplicates().shape[0]
        print(f"{name}: {len(df)} windows, {n_subjects} subjects "
              f"({sorted(df.subject_id.unique())})")

    print(f"\nWrote splits to {out_dir}/")


if __name__ == "__main__":
    main()
