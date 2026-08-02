# TFLite Export Report (Phase 2)

Source model: `models\stress_mlp.keras`
Exported: `models\stress_classifier.tflite` (4.1 KB, optimize=True)

## Correctness verification

- Samples checked: 135 (held-out `splits/test.csv`)
- All predicted classes match: **True**
- Mismatches: 0
- Max absolute softmax-probability drift: 0.000000
- Feature order (must be matched exactly by any caller): ['blink_rate_per_min', 'ear_mean', 'ear_std', 'ear_min', 'mean_hr_bpm', 'sdnn_ms', 'rmssd_ms', 'pnn50_pct', 'lf_power', 'hf_power', 'lf_hf_ratio']
- Label order (output index 0/1/2): ['Relaxed', 'Moderate', 'High']