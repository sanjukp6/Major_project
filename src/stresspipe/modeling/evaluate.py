"""Evaluation methodology for Phase 2: subject-grouped cross-validation (primary), a
single confirmatory held-out-test check (secondary), and the flagged-subjects ablation --
plus the neutral, metrics-first model comparison table. See PLAN.md's
"Phase 2: Modeling design decisions" for the full reasoning."""
import numpy as np
import pandas as pd
from sklearn.dummy import DummyClassifier
from sklearn.metrics import accuracy_score, classification_report, confusion_matrix, f1_score
from sklearn.model_selection import StratifiedGroupKFold

from stresspipe.config import Config
from stresspipe.modeling.features import LABEL_ORDER, MODEL_FEATURES, get_feature_label_arrays
from stresspipe.modeling.train import train_candidate

EXPORTABLE = {"logistic_regression": False, "random_forest": False, "svm": False, "mlp": True}


def compute_metrics(y_true: np.ndarray, y_pred: np.ndarray, labels: list[str] = LABEL_ORDER) -> dict:
    label_idx = list(range(len(labels)))
    return dict(
        accuracy=float(accuracy_score(y_true, y_pred)),
        macro_f1=float(f1_score(y_true, y_pred, average="macro", labels=label_idx, zero_division=0)),
        classification_report=classification_report(
            y_true, y_pred, labels=label_idx, target_names=labels, output_dict=True, zero_division=0,
        ),
        confusion_matrix=confusion_matrix(y_true, y_pred, labels=label_idx).tolist(),
    )


def _param_count(name: str, model) -> int:
    if name == "dummy":
        return 0
    if name == "mlp":
        return int(model.count_params())
    clf = model.named_steps["clf"]
    if name == "logistic_regression":
        return int(clf.coef_.size + clf.intercept_.size)
    if name == "random_forest":
        return int(clf.n_estimators)
    if name == "svm":
        return int(clf.support_vectors_.shape[0])
    raise ValueError(f"Unknown candidate name: {name}")


def _fit_and_predict(name: str, X_train, y_train, X_test, cfg: Config):
    if name == "dummy":
        import time
        model = DummyClassifier(strategy="most_frequent", random_state=cfg.modeling.seed)
        start = time.perf_counter()
        model.fit(X_train, y_train)
        fit_seconds = time.perf_counter() - start
    else:
        model, fit_seconds = train_candidate(name, X_train, y_train, cfg)
    return model, model.predict(X_test), fit_seconds


def run_group_cv(df: pd.DataFrame, candidate_name: str, cfg: Config,
                  feature_cols: list[str] = MODEL_FEATURES) -> dict:
    """Primary evaluation: StratifiedGroupKFold by subject_id, pooling out-of-fold
    predictions across all folds before computing metrics (not averaging per-fold metrics
    -- with ~4 subjects/fold, per-fold metrics are too noisy to average meaningfully)."""
    X, y, groups = get_feature_label_arrays(df, feature_cols)
    cv = StratifiedGroupKFold(n_splits=cfg.modeling.cv.n_splits, shuffle=cfg.modeling.cv.shuffle,
                               random_state=cfg.modeling.seed if cfg.modeling.cv.shuffle else None)

    y_true_pooled, y_pred_pooled = [], []
    fit_seconds_list, param_counts = [], []
    fold_info = []

    for fold_idx, (train_idx, test_idx) in enumerate(cv.split(X, y, groups)):
        X_train, y_train = X[train_idx], y[train_idx]
        X_test, y_test = X[test_idx], y[test_idx]

        model, y_pred, fit_seconds = _fit_and_predict(candidate_name, X_train, y_train, X_test, cfg)

        y_true_pooled.append(y_test)
        y_pred_pooled.append(y_pred)
        fit_seconds_list.append(fit_seconds)
        param_counts.append(_param_count(candidate_name, model))

        class_counts = {LABEL_ORDER[c]: int(n) for c, n in zip(*np.unique(y_test, return_counts=True))}
        fold_info.append(dict(fold=fold_idx, subjects=sorted(set(groups[test_idx])),
                               n_test=int(len(test_idx)), class_counts=class_counts))

    y_true = np.concatenate(y_true_pooled)
    y_pred = np.concatenate(y_pred_pooled)
    metrics = compute_metrics(y_true, y_pred)
    metrics.update(
        mean_fit_seconds=float(np.mean(fit_seconds_list)),
        mean_param_count=float(np.mean(param_counts)),
        exportable=EXPORTABLE.get(candidate_name, False),
        fold_info=fold_info,
    )
    return metrics


def final_holdout_check(candidate_name: str, train_df: pd.DataFrame, test_df: pd.DataFrame,
                         cfg: Config, feature_cols: list[str] = MODEL_FEATURES) -> dict:
    """Secondary: fits a FRESH model on splits/train.csv, evaluates once on the untouched
    splits/test.csv. A single, low-powered (3 subjects) confirmatory data point -- its job
    is catching gross overfitting/leakage, not being the headline number.

    IMPORTANT: this always trains a new model from scratch. Do NOT use this to check the
    real performance of a model you've already trained and are about to save/deploy --
    for the MLP specifically, a fresh fit here takes the internal-random-split
    early-stopping fallback in train.KerasMLPClassifier.fit() (no external val set is
    passed through), which can converge to a meaningfully different model than one trained
    with a real validation set. This bug produced a wrong, overly rosy "final model"
    accuracy in the repo's history (0.644 reported vs. 0.289 actual for the saved model) --
    see PLAN.md's "Phase 2" section. Use evaluate_fitted_model() below instead whenever an
    already-fitted model object is available."""
    X_train, y_train, _ = get_feature_label_arrays(train_df, feature_cols)
    X_test, y_test, _ = get_feature_label_arrays(test_df, feature_cols)

    model, y_pred, fit_seconds = _fit_and_predict(candidate_name, X_train, y_train, X_test, cfg)
    metrics = compute_metrics(y_test, y_pred)
    metrics.update(
        mean_fit_seconds=fit_seconds,
        mean_param_count=_param_count(candidate_name, model),
        exportable=EXPORTABLE.get(candidate_name, False),
    )
    return metrics


def evaluate_fitted_model(model, X_test: np.ndarray, y_test: np.ndarray) -> dict:
    """Scores an ALREADY-FITTED model against test data -- no retraining, no early-stopping
    validation splitting, nothing but model.predict(). Use this (not final_holdout_check,
    which always fits its own fresh model) to check the real performance of a specific
    model object before saving/exporting it -- see the warning on final_holdout_check."""
    y_pred = model.predict(X_test)
    return compute_metrics(y_test, y_pred)


def compare_candidates(df: pd.DataFrame, trust_flags: pd.DataFrame, cfg: Config,
                        feature_cols: list[str] = MODEL_FEATURES) -> dict:
    """Runs run_group_cv for every candidate (+ dummy baseline), twice: once on the full
    cohort, once on the trusted-only ablation (drops s8/s9/s14). Returns
    {"full_cohort": {name: metrics}, "trusted_only": {name: metrics}}."""
    from stresspipe.modeling.data import filter_trusted

    names = list(cfg.modeling.candidates) + ["dummy"]
    results = {"full_cohort": {}, "trusted_only": {}}

    for cohort, cohort_df in [
        ("full_cohort", df),
        ("trusted_only", filter_trusted(df, trust_flags, trusted_only=True)),
    ]:
        for name in names:
            results[cohort][name] = run_group_cv(cohort_df, name, cfg, feature_cols)

    return results


def summary_table(cohort_results: dict[str, dict]) -> pd.DataFrame:
    """Builds the top-level Model/Accuracy/Macro-F1/Params/Training Time/Exportable table
    for one cohort's results dict (as returned per-cohort by compare_candidates)."""
    rows = []
    for name, metrics in cohort_results.items():
        rows.append(dict(
            model=name,
            accuracy=metrics["accuracy"],
            macro_f1=metrics["macro_f1"],
            params=metrics["mean_param_count"],
            training_time_sec=metrics["mean_fit_seconds"],
            exportable=metrics["exportable"],
        ))
    return pd.DataFrame(rows)
