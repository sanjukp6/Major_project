# TFLite Export Report (Phase 2)

Source model: `models\stress_mlp.keras`
Exported: `models\stress_classifier.tflite` (4.3 KB, optimize=True)

## Correctness verification

- Samples checked: 135 (held-out `splits/test.csv`)
- All predicted classes match: **True**
- Mismatches: 0
- Max absolute softmax-probability drift: 0.000000
- Feature order (must be matched exactly by any caller): ['blink_rate_per_min', 'ear_mean', 'ear_std', 'ear_min', 'mean_hr_bpm', 'sdnn_ms', 'rmssd_ms', 'pnn50_pct', 'lf_power', 'hf_power', 'lf_hf_ratio']
- Label order (output index 0/1/2): ['Relaxed', 'Moderate', 'High']

**Deployment requirement**: features are baseline-relative (delta from the subject's own T1/resting mean). Any caller of this .tflite file must first collect a short resting-state calibration recording per user and subtract its per-feature mean before feeding live windows to the model -- this is not a one-shot cold-start predictor.