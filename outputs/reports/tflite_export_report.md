# TFLite Export Report (Phase 2)

Source model: `models\stress_mlp.keras`
Exported: `models\stress_classifier.tflite` (4.1 KB, optimize=True)

## Correctness verification

- Samples checked: 45 (held-out `splits/test.csv`)
- All predicted classes match: **True**
- Mismatches: 0
- Max absolute softmax-probability drift: 0.000000
- Feature order (must be matched exactly by any caller): ['blink_rate_per_min', 'ear_mean', 'ear_std', 'ear_min', 'mean_hr_bpm', 'sdnn_ms', 'rmssd_ms', 'pnn50_pct', 'lf_power', 'hf_power', 'lf_hf_ratio']
- Label order (output index 0/1/2): ['Relaxed', 'Moderate', 'High']

**Note**: this verification only proves the `.tflite` file faithfully reproduces the
source `.keras` model's predictions (numeric conversion correctness) -- it says nothing
about whether that source model is actually *accurate*. It turned out not to be: see the
correction in `outputs/reports/final_model_report.md` (real held-out accuracy 0.289, not
the 0.644 originally reported). This exported file should be treated as provisional, not
a finalized deployment artifact, until the model selection is revisited at 40 subjects.