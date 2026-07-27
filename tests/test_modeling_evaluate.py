from types import SimpleNamespace

import numpy as np
import pandas as pd

from stresspipe.modeling.evaluate import compute_metrics, evaluate_fitted_model, run_group_cv
from stresspipe.modeling.features import LABEL_ORDER, MODEL_FEATURES


def _fake_cfg(n_splits=3, mlp_epochs=100) -> SimpleNamespace:
    return SimpleNamespace(
        modeling=SimpleNamespace(
            seed=42,
            cv=SimpleNamespace(n_splits=n_splits, shuffle=True),
            candidates=["logistic_regression", "random_forest", "svm", "mlp"],
            logistic_regression=SimpleNamespace(max_iter=1000),
            random_forest=SimpleNamespace(n_estimators=50, max_depth=4, min_samples_leaf=1),
            svm=SimpleNamespace(kernel="rbf", C=1.0, gamma="scale"),
            mlp=SimpleNamespace(hidden_units=[8, 4], dropout=0.1, epochs=mlp_epochs,
                                 batch_size=8, early_stopping_patience=15, learning_rate=0.02),
        )
    )


def _make_easy_synthetic_df(n_subjects_per_class=4, rows_per_subject=5, seed=0) -> pd.DataFrame:
    """Well-separated per-class clusters (mean 0/5/10, std 0.5) -- any reasonable
    classifier should get near-perfect accuracy, comfortably beating a ~1/3 baseline."""
    rng = np.random.RandomState(seed)
    class_means = {"Relaxed": 0.0, "Moderate": 5.0, "High": 10.0}
    rows = []
    subj_counter = 0
    for label, mean in class_means.items():
        for _ in range(n_subjects_per_class):
            subj = f"s{subj_counter}"
            subj_counter += 1
            for _ in range(rows_per_subject):
                values = rng.normal(loc=mean, scale=0.5, size=len(MODEL_FEATURES))
                row = dict(zip(MODEL_FEATURES, values))
                row["subject_id"] = subj
                row["label"] = label
                rows.append(row)
    return pd.DataFrame(rows)


def test_group_cv_no_subject_leakage_across_folds():
    df = _make_easy_synthetic_df()
    cfg = _fake_cfg()
    metrics = run_group_cv(df, "logistic_regression", cfg)

    all_subjects = df.subject_id.unique().tolist()
    seen = []
    for fold in metrics["fold_info"]:
        seen.extend(fold["subjects"])
    assert sorted(seen) == sorted(all_subjects)  # every subject appears in exactly one fold


def test_logreg_random_forest_and_svm_beat_random_baseline():
    df = _make_easy_synthetic_df()
    cfg = _fake_cfg()
    for name in ["logistic_regression", "random_forest", "svm"]:
        metrics = run_group_cv(df, name, cfg)
        assert metrics["accuracy"] > 0.7, f"{name} accuracy too low: {metrics['accuracy']}"


def test_mlp_candidate_trains_without_error_and_beats_random_baseline():
    df = _make_easy_synthetic_df()
    cfg = _fake_cfg()
    metrics = run_group_cv(df, "mlp", cfg)
    assert metrics["accuracy"] > 0.7, f"mlp accuracy too low: {metrics['accuracy']}"
    assert metrics["exportable"] is True


def test_compute_metrics_matches_hand_computed_confusion_matrix():
    # 0=Relaxed, 1=Moderate, 2=High
    y_true = np.array([0, 0, 1, 1, 2, 2])
    y_pred = np.array([0, 1, 1, 1, 2, 0])

    metrics = compute_metrics(y_true, y_pred)

    expected_cm = [
        [1, 1, 0],  # true Relaxed: 1 correct, 1 predicted Moderate
        [0, 2, 0],  # true Moderate: both predicted Moderate
        [1, 0, 1],  # true High: 1 predicted Relaxed, 1 correct
    ]
    assert metrics["confusion_matrix"] == expected_cm
    assert metrics["accuracy"] == 4 / 6
    assert set(metrics["classification_report"].keys()) >= set(LABEL_ORDER)


def test_evaluate_fitted_model_does_not_retrain():
    # Regression test: 11_train_final_model.py used to call final_holdout_check(), which
    # always fits a FRESH model internally -- for the MLP, that took a different code path
    # (no external validation set passed through) than the model actually being saved, so
    # the reported "held-out accuracy" measured the wrong model entirely (0.644 reported
    # vs. 0.289 actual for the real saved model). evaluate_fitted_model() must score
    # whatever model object it's given, as-is, with zero fitting.
    class FakeModel:
        def fit(self, *args, **kwargs):
            raise AssertionError(
                "evaluate_fitted_model must not call fit() -- it should score the "
                "already-fitted model exactly as given, never retrain one"
            )

        def predict(self, X):
            return np.zeros(len(X), dtype=int)  # always predicts class 0 (Relaxed)

    X_test = np.zeros((4, len(MODEL_FEATURES)))
    y_test = np.array([0, 0, 1, 2])  # 2 of 4 rows are truly class 0

    metrics = evaluate_fitted_model(FakeModel(), X_test, y_test)

    assert metrics["accuracy"] == 0.5
