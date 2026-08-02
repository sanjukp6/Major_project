"""Phase 2, Round 1: compares four model candidates (Logistic Regression, Random Forest,
SVM, MLP) + a dummy baseline via subject-grouped cross-validation, on both the full
cohort and the trusted-only (flagged subjects excluded, per outputs/reports/
subject_trust_flags.csv) ablation. Writes
outputs/reports/model_comparison_report.md (human-readable) and
outputs/reports/model_comparison_metrics.csv (machine-readable, git-tracked so metric
changes across reruns are diffable).

This does NOT pick a model automatically -- read the report, then set
config.modeling.selected_model by hand before running 11_train_final_model.py. See
PLAN.md's "Phase 2: Modeling design decisions" for the full reasoning."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import pandas as pd

from stresspipe.config import load_config
from stresspipe.modeling.data import load_labeled_features, load_trust_flags
from stresspipe.modeling.evaluate import compare_candidates, summary_table
from stresspipe.modeling.features import resolve_feature_cols, to_baseline_relative

DISPLAY_NAMES = {
    "logistic_regression": "Logistic Regression",
    "random_forest": "Random Forest",
    "svm": "SVM (RBF)",
    "mlp": "MLP",
    "dummy": "Dummy (majority class)",
}


def _markdown_table(headers: list[str], rows: list[list[str]]) -> str:
    lines = ["| " + " | ".join(headers) + " |", "|" + "|".join(["---"] * len(headers)) + "|"]
    for row in rows:
        lines.append("| " + " | ".join(row) + " |")
    return "\n".join(lines)


def _format_summary_table(df: pd.DataFrame) -> str:
    headers = ["Model", "Accuracy", "Macro-F1", "Params", "Training Time", "Exportable"]
    rows = []
    for _, r in df.iterrows():
        rows.append([
            DISPLAY_NAMES.get(r["model"], r["model"]),
            f"{r['accuracy']:.3f}", f"{r['macro_f1']:.3f}", f"{r['params']:.0f}",
            f"{r['training_time_sec']:.2f}s", "Yes" if r["exportable"] else "No",
        ])
    return _markdown_table(headers, rows)


def _best_by_macro_f1(cohort_results: dict, candidate_names: list[str]) -> str:
    """Best macro-F1 among the real candidates (excludes dummy) for one cohort's results --
    purely informational; a human still confirms this in config.yaml."""
    return max(candidate_names, key=lambda name: cohort_results[name]["macro_f1"])


def main():
    cfg = load_config()
    features = load_labeled_features(cfg)
    trust_flags = load_trust_flags(cfg)
    feature_cols = resolve_feature_cols(cfg)

    if cfg.modeling.baseline_relative_features:
        features = to_baseline_relative(features, feature_cols=feature_cols)
        print("Using baseline-relative features (each subject's own T1 mean subtracted)")

    print(f"Loaded {len(features)} windows, {features.subject_id.nunique()} subjects")
    print(f"Running {cfg.modeling.cv.n_splits}-fold subject-grouped CV for "
          f"{cfg.modeling.candidates} + dummy baseline, on both full-cohort and "
          f"trusted-only cohorts...")

    results = compare_candidates(features, trust_flags, cfg, feature_cols=feature_cols)

    out_dir = Path("outputs/reports")
    out_dir.mkdir(parents=True, exist_ok=True)

    lines = ["# Model Comparison Report (Phase 2, Round 1)\n"]
    lines.append(f"{len(features)} windows, {features.subject_id.nunique()} subjects. "
                  f"{cfg.modeling.cv.n_splits}-fold subject-grouped cross-validation "
                  "(StratifiedGroupKFold), out-of-fold predictions pooled before computing "
                  "metrics. See PLAN.md for full methodology.\n")

    n_subjects = features.subject_id.nunique()
    n_trusted = trust_flags.loc[trust_flags["trusted"], "subject_id"].nunique()
    flagged_subjects = sorted(trust_flags.loc[~trust_flags["trusted"], "subject_id"].unique())

    metrics_rows = []
    cohort_labels = {
        "full_cohort": f"Full cohort ({n_subjects} subjects)",
        "trusted_only": f"Trusted-only ablation ({n_trusted} subjects; "
                         f"{', '.join(flagged_subjects)} excluded)",
    }
    for cohort_key in ["full_cohort", "trusted_only"]:
        cohort_label = cohort_labels[cohort_key]
        cohort_results = results[cohort_key]
        lines.append(f"## {cohort_label}\n")
        table = summary_table(cohort_results)
        lines.append(_format_summary_table(table))
        lines.append("")

        for name, metrics in cohort_results.items():
            metrics_rows.append(dict(
                cohort=cohort_key, model=name, accuracy=metrics["accuracy"],
                macro_f1=metrics["macro_f1"], params=metrics["mean_param_count"],
                training_time_sec=metrics["mean_fit_seconds"], exportable=metrics["exportable"],
            ))

        lines.append("### Per-fold subject/class breakdown\n")
        # Fold assignment is identical across candidates within a cohort (same seed/split
        # logic), so show it once using any one candidate's fold_info.
        any_candidate = next(iter(cohort_results))
        for fold in cohort_results[any_candidate]["fold_info"]:
            lines.append(f"- Fold {fold['fold']}: {fold['n_test']} windows, "
                          f"subjects {fold['subjects']}, class counts {fold['class_counts']}")
        lines.append("")

        lines.append("### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)\n")
        for name, metrics in cohort_results.items():
            lines.append(f"**{DISPLAY_NAMES.get(name, name)}**: {metrics['confusion_matrix']}")
        lines.append("")

    real_candidates = list(cfg.modeling.candidates)
    winner_full = _best_by_macro_f1(results["full_cohort"], real_candidates)
    winner_trusted = _best_by_macro_f1(results["trusted_only"], real_candidates)

    lines.append("## Decision (informational -- confirm by hand before Round 2)\n")
    lines.append(f"Best macro-F1 on full-cohort CV: **{DISPLAY_NAMES.get(winner_full, winner_full)}** "
                  f"({results['full_cohort'][winner_full]['macro_f1']:.3f})")
    lines.append(f"Best macro-F1 on trusted-only CV: **{DISPLAY_NAMES.get(winner_trusted, winner_trusted)}** "
                  f"({results['trusted_only'][winner_trusted]['macro_f1']:.3f})")
    if winner_full == winner_trusted:
        lines.append(f"\nBoth cohort views agree on **{DISPLAY_NAMES.get(winner_full, winner_full)}** "
                      "as the neutral, metrics-first winner. Still confirm against the final "
                      "`splits/test.csv` check (via `11_train_final_model.py`) before locking "
                      "in `config.modeling.selected_model` -- one held-out check should not "
                      "override CV alone, but a large disagreement is worth investigating.")
    else:
        lines.append(f"\nThe two cohort views disagree on the winner -- this itself is useful "
                      f"information (sensitivity to the {len(flagged_subjects)} flagged "
                      "subjects). Do not silently pick one; read the full tables above and the "
                      "per-fold breakdown before deciding, and note the reasoning in "
                      "`config.yaml`'s `modeling.selected_model` comment.")
    if not results["full_cohort"][winner_full]["exportable"]:
        lines.append(f"\n**Note**: {DISPLAY_NAMES.get(winner_full, winner_full)} is not natively "
                      "TFLite-exportable. See PLAN.md's \"Deployability\" section for the two "
                      "options (accuracy-comparable MLP retrain, or ONNX-based conversion) "
                      "before proceeding to export.")

    report_path = out_dir / "model_comparison_report.md"
    report_path.write_text("\n".join(lines))
    print(f"\nWrote {report_path}")

    metrics_path = out_dir / "model_comparison_metrics.csv"
    pd.DataFrame(metrics_rows).to_csv(metrics_path, index=False)
    print(f"Wrote {metrics_path}")

    print(f"\nSuggested (not yet applied) winner by full-cohort macro-F1: {winner_full}")
    print("Read the report, then set modeling.selected_model in config/config.yaml by hand.")


if __name__ == "__main__":
    main()
