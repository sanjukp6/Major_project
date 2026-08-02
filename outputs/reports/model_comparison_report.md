# Model Comparison Report (Phase 2, Round 1)

830 windows, 56 subjects. 5-fold subject-grouped cross-validation (StratifiedGroupKFold), out-of-fold predictions pooled before computing metrics. See PLAN.md for full methodology.

## Full cohort (56 subjects)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.602 | 0.579 | 36 | 0.03s | No |
| Random Forest | 0.612 | 0.587 | 200 | 0.77s | No |
| SVM (RBF) | 0.608 | 0.593 | 459 | 0.02s | No |
| MLP | 0.614 | 0.607 | 355 | 36.38s | Yes |
| Dummy (majority class) | 0.380 | 0.183 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 170 windows, subjects ['s19', 's23', 's27', 's29', 's31', 's37', 's44', 's49', 's51', 's54', 's55', 's56'], class counts {'Relaxed': 60, 'Moderate': 65, 'High': 45}
- Fold 1: 165 windows, subjects ['s13', 's14', 's25', 's28', 's32', 's36', 's41', 's42', 's53', 's8', 's9'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 2: 165 windows, subjects ['s1', 's15', 's18', 's20', 's26', 's33', 's34', 's43', 's45', 's48', 's7'], class counts {'Relaxed': 55, 'Moderate': 55, 'High': 55}
- Fold 3: 165 windows, subjects ['s10', 's12', 's2', 's22', 's3', 's30', 's38', 's4', 's47', 's5', 's6'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 4: 165 windows, subjects ['s11', 's16', 's17', 's21', 's24', 's35', 's39', 's40', 's46', 's50', 's52'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[249, 28, 3], [57, 172, 86], [32, 124, 79]]
**Random Forest**: [[247, 25, 8], [37, 192, 86], [19, 147, 69]]
**SVM (RBF)**: [[254, 23, 3], [38, 161, 116], [21, 124, 90]]
**MLP**: [[254, 22, 4], [31, 146, 138], [15, 110, 110]]
**Dummy (majority class)**: [[0, 280, 0], [0, 315, 0], [0, 235, 0]]

## Trusted-only ablation (40 subjects; s14, s22, s28, s30, s32, s33, s35, s37, s40, s41, s48, s49, s52, s53, s8, s9 excluded)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.583 | 0.559 | 36 | 0.03s | No |
| Random Forest | 0.569 | 0.538 | 200 | 0.71s | No |
| SVM (RBF) | 0.600 | 0.579 | 335 | 0.02s | No |
| MLP | 0.619 | 0.609 | 355 | 25.60s | Yes |
| Dummy (majority class) | 0.381 | 0.184 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 110 windows, subjects ['s12', 's18', 's20', 's27', 's3', 's43', 's5', 's56'], class counts {'Relaxed': 40, 'Moderate': 40, 'High': 30}
- Fold 1: 120 windows, subjects ['s1', 's19', 's2', 's23', 's25', 's26', 's29', 's45'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 2: 120 windows, subjects ['s11', 's13', 's31', 's34', 's36', 's42', 's47', 's50'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 3: 120 windows, subjects ['s10', 's24', 's38', 's39', 's4', 's54', 's6', 's7'], class counts {'Relaxed': 40, 'Moderate': 50, 'High': 30}
- Fold 4: 120 windows, subjects ['s15', 's16', 's17', 's21', 's44', 's46', 's51', 's55'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[178, 21, 1], [59, 105, 61], [36, 68, 61]]
**Random Forest**: [[183, 13, 4], [31, 115, 79], [16, 111, 38]]
**SVM (RBF)**: [[184, 13, 3], [28, 116, 81], [13, 98, 54]]
**MLP**: [[182, 13, 5], [26, 98, 101], [16, 64, 85]]
**Dummy (majority class)**: [[0, 200, 0], [0, 225, 0], [0, 165, 0]]

## Decision (informational -- confirm by hand before Round 2)

Best macro-F1 on full-cohort CV: **MLP** (0.607)
Best macro-F1 on trusted-only CV: **MLP** (0.609)

Both cohort views agree on **MLP** as the neutral, metrics-first winner. Still confirm against the final `splits/test.csv` check (via `11_train_final_model.py`) before locking in `config.modeling.selected_model` -- one held-out check should not override CV alone, but a large disagreement is worth investigating.