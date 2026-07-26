# Model Comparison Report (Phase 2, Round 1)

300 windows, 20 subjects. 5-fold subject-grouped cross-validation (StratifiedGroupKFold), out-of-fold predictions pooled before computing metrics. See PLAN.md for full methodology.

## Full cohort (20 subjects)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.450 | 0.438 | 36 | 0.01s | No |
| Random Forest | 0.487 | 0.444 | 200 | 0.28s | No |
| SVM (RBF) | 0.490 | 0.467 | 208 | 0.00s | No |
| MLP | 0.477 | 0.472 | 355 | 12.15s | Yes |
| Dummy (majority class) | 0.367 | 0.179 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 60 windows, subjects ['s16', 's20', 's7', 's8'], class counts {'Relaxed': 20, 'Moderate': 20, 'High': 20}
- Fold 1: 60 windows, subjects ['s10', 's11', 's17', 's19'], class counts {'Relaxed': 20, 'Moderate': 25, 'High': 15}
- Fold 2: 60 windows, subjects ['s1', 's12', 's13', 's6'], class counts {'Relaxed': 20, 'Moderate': 15, 'High': 25}
- Fold 3: 60 windows, subjects ['s14', 's18', 's4', 's5'], class counts {'Relaxed': 20, 'Moderate': 25, 'High': 15}
- Fold 4: 60 windows, subjects ['s15', 's2', 's3', 's9'], class counts {'Relaxed': 20, 'Moderate': 25, 'High': 15}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[76, 11, 13], [22, 37, 51], [15, 53, 22]]
**Random Forest**: [[75, 20, 5], [22, 60, 28], [25, 54, 11]]
**SVM (RBF)**: [[69, 28, 3], [17, 62, 31], [11, 63, 16]]
**MLP**: [[75, 22, 3], [19, 42, 49], [8, 56, 26]]
**Dummy (majority class)**: [[0, 100, 0], [0, 110, 0], [0, 90, 0]]

## Trusted-only ablation (s8/s9/s14 excluded)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.522 | 0.518 | 36 | 0.01s | No |
| Random Forest | 0.486 | 0.466 | 200 | 0.28s | No |
| SVM (RBF) | 0.490 | 0.483 | 178 | 0.00s | No |
| MLP | 0.490 | 0.488 | 355 | 9.08s | Yes |
| Dummy (majority class) | 0.373 | 0.181 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 60 windows, subjects ['s1', 's18', 's2', 's6'], class counts {'Relaxed': 20, 'Moderate': 15, 'High': 25}
- Fold 1: 60 windows, subjects ['s12', 's16', 's4', 's5'], class counts {'Relaxed': 20, 'Moderate': 20, 'High': 20}
- Fold 2: 45 windows, subjects ['s10', 's11', 's7'], class counts {'Relaxed': 15, 'Moderate': 20, 'High': 10}
- Fold 3: 45 windows, subjects ['s15', 's17', 's19'], class counts {'Relaxed': 15, 'Moderate': 20, 'High': 10}
- Fold 4: 45 windows, subjects ['s13', 's20', 's3'], class counts {'Relaxed': 15, 'Moderate': 20, 'High': 10}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[62, 15, 8], [20, 41, 34], [8, 37, 30]]
**Random Forest**: [[62, 19, 4], [14, 46, 35], [17, 42, 16]]
**SVM (RBF)**: [[55, 23, 7], [10, 51, 34], [8, 48, 19]]
**MLP**: [[61, 14, 10], [14, 39, 42], [9, 41, 25]]
**Dummy (majority class)**: [[0, 85, 0], [0, 95, 0], [0, 75, 0]]

## Decision (informational -- confirm by hand before Round 2)

Best macro-F1 on full-cohort CV: **MLP** (0.472)
Best macro-F1 on trusted-only CV: **Logistic Regression** (0.518)

The two cohort views disagree on the winner -- this itself is useful information (sensitivity to the 3 flagged subjects). Do not silently pick one; read the full tables above and the per-fold breakdown before deciding, and note the reasoning in `config.yaml`'s `modeling.selected_model` comment.