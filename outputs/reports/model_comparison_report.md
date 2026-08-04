# Model Comparison Report (Phase 2, Round 1)

830 windows, 56 subjects. 5-fold subject-grouped cross-validation (StratifiedGroupKFold), out-of-fold predictions pooled before computing metrics. See PLAN.md for full methodology.

## Full cohort (56 subjects)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.606 | 0.579 | 24 | 0.02s | No |
| Random Forest | 0.595 | 0.565 | 200 | 0.69s | No |
| SVM (RBF) | 0.620 | 0.602 | 439 | 0.02s | No |
| MLP | 0.608 | 0.600 | 307 | 31.29s | Yes |
| Dummy (majority class) | 0.380 | 0.183 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 170 windows, subjects ['s19', 's23', 's27', 's29', 's31', 's37', 's44', 's49', 's51', 's54', 's55', 's56'], class counts {'Relaxed': 60, 'Moderate': 65, 'High': 45}
- Fold 1: 165 windows, subjects ['s13', 's14', 's25', 's28', 's32', 's36', 's41', 's42', 's53', 's8', 's9'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 2: 165 windows, subjects ['s1', 's15', 's18', 's20', 's26', 's33', 's34', 's43', 's45', 's48', 's7'], class counts {'Relaxed': 55, 'Moderate': 55, 'High': 55}
- Fold 3: 165 windows, subjects ['s10', 's12', 's2', 's22', 's3', 's30', 's38', 's4', 's47', 's5', 's6'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}
- Fold 4: 165 windows, subjects ['s11', 's16', 's17', 's21', 's24', 's35', 's39', 's40', 's46', 's50', 's52'], class counts {'Relaxed': 55, 'Moderate': 65, 'High': 45}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[249, 29, 2], [53, 180, 82], [33, 128, 74]]
**Random Forest**: [[251, 20, 9], [31, 187, 97], [20, 159, 56]]
**SVM (RBF)**: [[256, 18, 6], [34, 174, 107], [21, 129, 85]]
**MLP**: [[253, 20, 7], [34, 115, 166], [21, 77, 137]]
**Dummy (majority class)**: [[0, 280, 0], [0, 315, 0], [0, 235, 0]]

## Trusted-only ablation (40 subjects; s14, s22, s28, s30, s32, s33, s35, s37, s40, s41, s48, s49, s52, s53, s8, s9 excluded)

| Model | Accuracy | Macro-F1 | Params | Training Time | Exportable |
|---|---|---|---|---|---|
| Logistic Regression | 0.614 | 0.595 | 24 | 0.02s | No |
| Random Forest | 0.580 | 0.554 | 200 | 0.61s | No |
| SVM (RBF) | 0.588 | 0.570 | 313 | 0.01s | No |
| MLP | 0.641 | 0.632 | 307 | 35.10s | Yes |
| Dummy (majority class) | 0.381 | 0.184 | 0 | 0.00s | No |

### Per-fold subject/class breakdown

- Fold 0: 110 windows, subjects ['s12', 's18', 's20', 's27', 's3', 's43', 's5', 's56'], class counts {'Relaxed': 40, 'Moderate': 40, 'High': 30}
- Fold 1: 120 windows, subjects ['s1', 's19', 's2', 's23', 's25', 's26', 's29', 's45'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 2: 120 windows, subjects ['s11', 's13', 's31', 's34', 's36', 's42', 's47', 's50'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}
- Fold 3: 120 windows, subjects ['s10', 's24', 's38', 's39', 's4', 's54', 's6', 's7'], class counts {'Relaxed': 40, 'Moderate': 50, 'High': 30}
- Fold 4: 120 windows, subjects ['s15', 's16', 's17', 's21', 's44', 's46', 's51', 's55'], class counts {'Relaxed': 40, 'Moderate': 45, 'High': 35}

### Confusion matrices (rows=true, cols=predicted, order Relaxed/Moderate/High)

**Logistic Regression**: [[179, 20, 1], [47, 114, 64], [26, 70, 69]]
**Random Forest**: [[181, 12, 7], [27, 117, 81], [14, 107, 44]]
**SVM (RBF)**: [[187, 10, 3], [22, 106, 97], [11, 100, 54]]
**MLP**: [[184, 12, 4], [27, 96, 102], [11, 56, 98]]
**Dummy (majority class)**: [[0, 200, 0], [0, 225, 0], [0, 165, 0]]

## Decision (informational -- confirm by hand before Round 2)

Best macro-F1 on full-cohort CV: **SVM (RBF)** (0.602)
Best macro-F1 on trusted-only CV: **MLP** (0.632)

The two cohort views disagree on the winner -- this itself is useful information (sensitivity to the 16 flagged subjects). Do not silently pick one; read the full tables above and the per-fold breakdown before deciding, and note the reasoning in `config.yaml`'s `modeling.selected_model` comment.

**Note**: SVM (RBF) is not natively TFLite-exportable. See PLAN.md's "Deployability" section for the two options (accuracy-comparable MLP retrain, or ONNX-based conversion) before proceeding to export.