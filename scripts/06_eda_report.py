"""EDA / sanity-check report: class balance, feature distributions per class, missingness,
correlation heatmap. Reads data/processed/features.csv (written by 03_run_pipeline.py)."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd
import seaborn as sns

FEATURE_COLS = [
    "mean_hr_bpm", "sdnn_ms", "rmssd_ms", "pnn50_pct", "lf_hf_ratio",
    "blink_rate_per_min", "ear_mean", "ear_std",
]


def main():
    processed_dir = Path("data/processed")
    fig_dir = Path("outputs/figures")
    report_dir = Path("outputs/reports")
    fig_dir.mkdir(parents=True, exist_ok=True)
    report_dir.mkdir(parents=True, exist_ok=True)

    features = pd.read_csv(processed_dir / "features.csv")
    features_all = pd.read_csv(processed_dir / "features_all.csv")

    lines = ["# EDA Summary\n"]

    lines.append(f"Total labeled windows: {len(features)}")
    lines.append(f"Subjects: {features.subject_id.nunique()} ({sorted(features.subject_id.unique())})\n")

    lines.append("## Class balance\n")
    lines.append(features["label"].value_counts().to_string() + "\n")

    lines.append("## Class balance per subject\n")
    lines.append(features.groupby(["subject_id", "label"]).size().unstack(fill_value=0).to_string() + "\n")

    lines.append("## Missingness\n")
    low_detect_frac = (features["frac_frames_face_detected"] < 0.9).mean()
    nan_hr_frac = features["mean_hr_bpm"].isna().mean()
    lines.append(f"Windows with <90% face-detected frames: {low_detect_frac:.1%}")
    lines.append(f"Windows with NaN HRV (too few peaks): {nan_hr_frac:.1%}")
    lines.append(f"Total rows discovered (incl. unlabeled/failed): {len(features_all)}, labeled: {len(features)}\n")

    # class distributions
    n_cols = 4
    n_rows = -(-len(FEATURE_COLS) // n_cols)
    fig, axes = plt.subplots(n_rows, n_cols, figsize=(4 * n_cols, 3.5 * n_rows))
    for ax, col in zip(axes.flat, FEATURE_COLS):
        sns.boxplot(data=features, x="label", y=col, ax=ax,
                    order=["Relaxed", "Moderate", "High"])
        ax.set_title(col)
    for ax in axes.flat[len(FEATURE_COLS):]:
        ax.axis("off")
    plt.tight_layout()
    plt.savefig(fig_dir / "feature_distributions_by_label.png", dpi=100)
    plt.close()

    # correlation heatmap
    numeric = features[FEATURE_COLS].select_dtypes(include="number")
    corr = numeric.corr()
    plt.figure(figsize=(8, 7))
    sns.heatmap(corr, annot=True, fmt=".2f", cmap="coolwarm", center=0, vmin=-1, vmax=1)
    plt.title("Feature correlation")
    plt.tight_layout()
    plt.savefig(fig_dir / "feature_correlation.png", dpi=100)
    plt.close()

    summary = "\n".join(lines)
    with open(report_dir / "eda_summary.md", "w") as f:
        f.write(summary)

    print(summary)
    print(f"\nSaved figures to {fig_dir}/ and report to {report_dir / 'eda_summary.md'}")


if __name__ == "__main__":
    main()
