# Model Comparison Report (Phase 2, Round 1)

830 windows, 56 subjects. 5-fold subject-grouped cross-validation (StratifiedGroupKFold), out-of-fold predictions pooled before computing metrics. See PLAN.md for full methodology.

## Full cohort (56 subjects)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.552 | 0.548 | 36 | 0.03s | No |
| Random Forest | 0.596 | 0.577 | 200 | 0.79s | No |
| SVM (RBF) | 0.560 | 0.550 | 533 | 0.03s | No |
| MLP | 0.565 | 0.564 | 355 | 26.27s | Yes |
| Dummy (majority class) | 0.380 | 0.183 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 170 windows, subjects ['s19', 's23', 's27', 's29', 's31', 's37', 's44', 's49', 's51', 's54', 's55', 's56'], class counts {'Relaxed': 60, 'Moderate': 65, 'High': 45}
- Fold 1: 165 windows, subjects ['s13', 's14', 's25', 's28', 's32', 's36', 's41', 's42', 's53', 's8', 's9'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 2: 165 windows, subjects ['s1', 's15', 's18', 's20', 's26', 's33', 's34', 's43', 's45', 's48', 's7'], class counts {'Relaxed': 55, 'Moderate': 55, 'High': 55}
- Fold 3: 165 windows, subjects ['s10', 's12', 's2', 's22', 's3', 's30', 's38', 's4', 's47', 's5', 's6'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 4: 165 windows, subjects ['s11', 's16', 's17', 's21', 's24', 's35', 's39', 's40', 's46', 's50', 's52'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[205, 57, 18], [55, 154, 106], [23, 113, 99]]
**Random Forest**: [[219, 49, 12], [60, 196, 59], [31, 124, 80]]
**SVM (RBF)**: [[205, 63, 12], [51, 177, 87], [24, 128, 83]]
**MLP**: [[209, 51, 20], [56, 142, 117], [19, 98, 118]]
**Dummy (majority class)**: [[0, 280, 0], [0, 315, 0], [0, 235, 0]]

## Trusted-only ablation (40 subjects; s14, s22, s28, s30, s32, s33, s35, s37, s40, s41, s48, s49, s52, s53, s8, s9 excluded)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.558 | 0.553 | 36 | 0.03s | No |
| Random Forest | 0.568 | 0.539 | 200 | 0.68s | No |
| SVM (RBF) | 0.569 | 0.544 | 386 | 0.02s | No |
| MLP | 0.534 | 0.525 | 355 | 28.68s | Yes |
| Dummy (majority class) | 0.381 | 0.184 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 110 windows, subjects ['s12', 's18', 's20', 's27', 's3', 's43', 's5', 's56'], class counts {'Relaxed': 40, 'Moderate': 40, 'High': 30}
- Fold 1: 120 windows, subjects ['s1', 's19', 's2', 's23', 's25', 's26', 's29', 's45'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 2: 120 windows, subjects ['s11', 's13', 's31', 's34', 's36', 's42', 's47', 's50'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 3: 120 windows, subjects ['s10', 's24', 's38', 's39', 's4', 's54', 's6', 's7'], class counts {'Relaxed': 40, 'Moderate': 50, 'High': 30}
- Fold 4: 120 windows, subjects ['s15', 's16', 's17', 's21', 's44', 's46', 's51', 's55'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[145, 42, 13], [45, 108, 72], [21, 68, 76]]
**Random Forest**: [[144, 46, 10], [37, 147, 41], [30, 91, 44]]
**SVM (RBF)**: [[147, 40, 13], [23, 144, 58], [30, 90, 45]]
**MLP**: [[143, 39, 18], [35, 115, 75], [18, 90, 57]]
**Dummy (majority class)**: [[0, 200, 0], [0, 225, 0], [0, 165, 0]]

## Decision (informational -- confirm by hand before Round 2)

Best macro-F1 on full-cohort CV: **Random Forest** (0.577)
Best macro-F1 on trusted-only CV: **Logistic Regression** (0.553)

The two cohort views disagree on the winner -- this itself is useful information (sensitivity to the 16 flagged subjects). Do not silently pick one; read the full tables above and the per-fold breakdown before deciding, and note the reasoning in `config.yaml`'s `modeling.selected_model` comment.

**Note**: Random Forest is not natively TFLite-exportable. See PLAN.md's "Deployability" section for the two options (accuracy-comparable MLP retrain, or ONNX-based conversion) before proceeding to export.