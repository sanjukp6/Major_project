# Final Model Report (Phase 2)

Selected model: **mlp**

Trained on 575 rows / 39 subjects (full cohort).

## Held-out test check

- Subjects: ['s16', 's2', 's29', 's30', 's31', 's34', 's36', 's39', 's48']
- Accuracy: 0.607
- Macro-F1: 0.605
- Confusion matrix (rows=true, cols=predicted, order Relaxed/Moderate/High): [[36, 5, 4], [2, 15, 23], [1, 18, 31]]

**Deployment note**: this model was trained on baseline-relative features (each feature expressed as a delta from the subject's own T1/resting mean, not an absolute value). Live inference needs the same per-user T1-equivalent resting calibration recording available before predicting -- see PLAN.md's "Baseline-relative features" section.