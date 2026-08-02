"""Phase 2: trains the final model (cfg.modeling.selected_model, set by hand after reading
outputs/reports/model_comparison_report.md) on data/processed/splits/train.csv, runs a
confirmatory check against splits/test.csv, and saves the artifact + a model_card.json
recording everything the export step and, eventually, an Android integration need to not
silently drift (feature order, label order, training subjects, ablation flag, git commit)."""
import json
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import joblib
import numpy as np

from stresspipe.config import load_config
from stresspipe.modeling.data import load_split, load_trust_flags, filter_trusted
from stresspipe.modeling.evaluate import evaluate_fitted_model
from stresspipe.modeling.features import (
    LABEL_ORDER, get_feature_label_arrays, resolve_feature_cols, to_baseline_relative,
)
from stresspipe.modeling.train import CANDIDATE_BUILDERS, train_candidate


def _git_commit_hash() -> str:
    try:
        return subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    except Exception:  # noqa: BLE001 -- model card should still be written without git info
        return "unknown"


def main():
    cfg = load_config()
    name = cfg.modeling.selected_model
    if not name:
        print("cfg.modeling.selected_model is not set. Read outputs/reports/"
              "model_comparison_report.md, then set it by hand in config/config.yaml.")
        sys.exit(1)
    if name not in CANDIDATE_BUILDERS:
        print(f"cfg.modeling.selected_model='{name}' is not a recognized candidate -- "
              f"must be one of {sorted(CANDIDATE_BUILDERS)}. Check config/config.yaml "
              f"for a typo.")
        sys.exit(1)

    train_df = load_split(cfg, "train")
    val_df = load_split(cfg, "val")
    test_df = load_split(cfg, "test")

    if cfg.modeling.baseline_relative_features:
        feature_cols_for_baseline = resolve_feature_cols(cfg)
        train_df = to_baseline_relative(train_df, feature_cols=feature_cols_for_baseline)
        val_df = to_baseline_relative(val_df, feature_cols=feature_cols_for_baseline)
        test_df = to_baseline_relative(test_df, feature_cols=feature_cols_for_baseline)
        print("Using baseline-relative features (each subject's own T1 mean subtracted)")

    if cfg.modeling.ablation.train_on_trusted_only:
        trust_flags = load_trust_flags(cfg)
        train_df = filter_trusted(train_df, trust_flags, trusted_only=True)
        val_df = filter_trusted(val_df, trust_flags, trusted_only=True)
        print(f"Ablation mode: training on trusted-only subjects "
              f"({train_df.subject_id.nunique()} train subjects)")

    print(f"Training '{name}' on {len(train_df)} rows / {train_df.subject_id.nunique()} "
          f"subjects ({sorted(train_df.subject_id.unique())})")

    feature_cols = resolve_feature_cols(cfg)
    X_train, y_train, _ = get_feature_label_arrays(train_df, feature_cols)
    chosen_seed = None
    if name == "mlp":
        X_val, y_val, _ = get_feature_label_arrays(val_df, feature_cols)
        n_trials = getattr(cfg.modeling.mlp, "seed_trials", 1)
        base_seed = cfg.modeling.seed
        best = None
        for trial in range(n_trials):
            trial_seed = base_seed + trial
            trial_model, trial_fit_seconds = train_candidate(
                name, X_train, y_train, cfg, X_val=X_val, y_val=y_val, seed=trial_seed,
            )
            val_metrics = evaluate_fitted_model(trial_model, X_val, y_val)
            # min-per-class recall, not just macro-F1, is the tie-breaker that actually
            # matters here -- the bug this loop exists to fix was a model with decent
            # macro-F1 but 0% recall on "High".
            cm = np.array(val_metrics["confusion_matrix"])
            per_class_recall = np.diag(cm) / cm.sum(axis=1).clip(min=1)
            min_recall = float(per_class_recall.min())
            print(f"  seed trial {trial} (seed={trial_seed}): val macro_f1="
                  f"{val_metrics['macro_f1']:.3f}, val min_class_recall={min_recall:.3f}")
            score = (min_recall, val_metrics["macro_f1"])
            if best is None or score > best[0]:
                best = (score, trial_seed, trial_model, trial_fit_seconds)
        _, chosen_seed, model, fit_seconds = best
        print(f"Chose seed={chosen_seed} (best val min-class-recall, tie-broken by macro-F1)")
    else:
        model, fit_seconds = train_candidate(name, X_train, y_train, cfg)
    print(f"Trained in {fit_seconds:.2f}s")

    X_test, y_test, _ = get_feature_label_arrays(test_df, feature_cols)
    holdout = evaluate_fitted_model(model, X_test, y_test)
    print(f"\nHeld-out test check ({len(test_df)} rows / {test_df.subject_id.nunique()} subjects):")
    print(f"  accuracy={holdout['accuracy']:.3f}  macro_f1={holdout['macro_f1']:.3f}")
    print(f"  confusion_matrix={holdout['confusion_matrix']}")

    models_dir = Path(cfg.paths.models_dir)
    models_dir.mkdir(parents=True, exist_ok=True)

    if name == "mlp":
        artifact_path = models_dir / "stress_mlp.keras"
        model.model.save(artifact_path)
    else:
        artifact_path = models_dir / f"stress_{name}.joblib"
        joblib.dump(model, artifact_path)
    print(f"\nSaved model to {artifact_path}")

    model_card = dict(
        selected_model=name,
        model_features=feature_cols,
        label_order=LABEL_ORDER,
        train_subjects=sorted(train_df.subject_id.unique().tolist()),
        n_train_rows=len(train_df),
        trained_on_trusted_only=cfg.modeling.ablation.train_on_trusted_only,
        baseline_relative_features=cfg.modeling.baseline_relative_features,
        mlp_chosen_seed=chosen_seed,
        held_out_test=dict(
            subjects=sorted(test_df.subject_id.unique().tolist()),
            accuracy=holdout["accuracy"], macro_f1=holdout["macro_f1"],
            confusion_matrix=holdout["confusion_matrix"],
        ),
        git_commit=_git_commit_hash(),
        timestamp_utc=datetime.now(timezone.utc).isoformat(),
        artifact_path=str(artifact_path),
    )
    model_card_path = models_dir / "model_card.json"
    model_card_path.write_text(json.dumps(model_card, indent=2))
    print(f"Wrote {model_card_path}")

    report_lines = [
        "# Final Model Report (Phase 2)\n",
        f"Selected model: **{name}**\n",
        f"Trained on {len(train_df)} rows / {train_df.subject_id.nunique()} subjects "
        f"({'trusted-only' if cfg.modeling.ablation.train_on_trusted_only else 'full cohort'}).\n",
        "## Held-out test check\n",
        f"- Subjects: {sorted(test_df.subject_id.unique().tolist())}",
        f"- Accuracy: {holdout['accuracy']:.3f}",
        f"- Macro-F1: {holdout['macro_f1']:.3f}",
        f"- Confusion matrix (rows=true, cols=predicted, order Relaxed/Moderate/High): "
        f"{holdout['confusion_matrix']}",
    ]
    if cfg.modeling.baseline_relative_features:
        report_lines.append(
            "\n**Deployment note**: this model was trained on baseline-relative features "
            "(each feature expressed as a delta from the subject's own T1/resting mean, "
            "not an absolute value). Live inference needs the same per-user T1-equivalent "
            "resting calibration recording available before predicting -- see PLAN.md's "
            "\"Baseline-relative features\" section."
        )
    out_dir = Path("outputs/reports")
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "final_model_report.md").write_text("\n".join(report_lines))
    print(f"Wrote {out_dir / 'final_model_report.md'}")


if __name__ == "__main__":
    main()
