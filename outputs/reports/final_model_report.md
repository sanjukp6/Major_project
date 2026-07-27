# Final Model Report (Phase 2)

Selected model: **mlp**

Trained on 210 rows / 14 subjects (full cohort).

## CORRECTION (2026-07-27)

The numbers originally reported here (accuracy 0.644, macro-F1 0.633) were **wrong**.
`scripts/11_train_final_model.py` used to call `evaluate.final_holdout_check()`, which
always fits a *fresh* model internally -- for the MLP specifically, that call path takes
`train.KerasMLPClassifier.fit()`'s internal-random-split early-stopping fallback (since no
external validation set is passed through), which can converge to a materially different
model than the one actually trained (with `splits/val.csv` as real validation data) and
saved to `models/stress_mlp.keras`. The reported numbers were measuring that other,
throwaway, never-saved model -- not the one that was actually exported to TFLite.

Fixed: `evaluate.evaluate_fitted_model()` now scores the already-fitted model object
directly (no retraining), and `11_train_final_model.py` uses it instead. Regression test:
`tests/test_modeling_evaluate.py::test_evaluate_fitted_model_does_not_retrain`.

## Held-out test check (corrected, real saved model)

- Subjects: ['s11', 's19', 's5']
- **Accuracy: 0.289**
- **Macro-F1: 0.294**
- Confusion matrix (rows=true, cols=predicted, order Relaxed/Moderate/High): [[6, 2, 7], [2, 7, 11], [0, 10, 0]]

This is worse than the dummy majority-class baseline and clearly worse than Logistic
Regression's real held-out result (accuracy 0.422, macro-F1 0.385 -- unaffected by this
bug, since sklearn models have no train/val-split distinction between CV-fold-fitting and
final-fitting). Retraining the MLP fresh (same process, `splits/val.csv` for early
stopping) 3 more times gave 0.511/0.400/0.511 accuracy -- better than this specific saved
run, but still with real run-to-run variance and no clear, consistent win over Logistic
Regression.

**Decision on hold**: per the student's own criteria ("if Logistic Regression clearly
outperforms, reconsider"), the MLP selection should be reconsidered -- but this is being
deliberately deferred until the dataset scales from 20 to 40 subjects (in progress), since
Phase 2 evaluation/training/export gets rerun anyway and the extra data may change the
answer. See `PLAN.md`'s "Phase 2" section for the full writeup. `models/stress_mlp.keras`
and `models/stress_classifier.tflite` remain on disk as-is (not deleted) but should be
treated as provisional, not a finalized deployment artifact, until this is revisited.
