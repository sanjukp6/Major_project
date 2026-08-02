"""Phase 2: converts the trained MLP (models/stress_mlp.keras) to TensorFlow Lite and
verifies the exported file's predictions match the original model's before trusting it --
TFLite conversion can silently drift numerically, this is actively checked, not assumed.

Refuses to run if models/model_card.json records a non-MLP winner: genuine TFLite export
isn't natively supported for sklearn models (the tree-ensemble path,
tensorflow_decision_forests, has no Windows pip wheel). See PLAN.md's "Deployability"
section for the two options in that case (accuracy-comparable MLP retrain, or an
ONNX-based conversion path) -- neither is attempted here automatically."""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import tensorflow as tf

from stresspipe.config import load_config
from stresspipe.modeling.data import load_split
from stresspipe.modeling.export_tflite import convert_to_tflite, verify_matches
from stresspipe.modeling.features import get_feature_label_arrays, to_baseline_relative


def main():
    cfg = load_config()
    models_dir = Path(cfg.paths.models_dir)
    model_card_path = models_dir / "model_card.json"

    if not model_card_path.exists():
        print(f"{model_card_path} not found -- run 11_train_final_model.py first.")
        sys.exit(1)

    try:
        model_card = json.loads(model_card_path.read_text())
    except json.JSONDecodeError as e:
        print(f"{model_card_path} is not valid JSON ({e}) -- rerun 11_train_final_model.py "
              f"to regenerate it.")
        sys.exit(1)

    required_keys = {"selected_model", "artifact_path", "model_features", "label_order"}
    missing_keys = required_keys - model_card.keys()
    if missing_keys:
        print(f"{model_card_path} is missing expected key(s) {sorted(missing_keys)} -- "
              f"looks stale or malformed. Rerun 11_train_final_model.py to regenerate it.")
        sys.exit(1)

    if model_card["selected_model"] != cfg.modeling.selected_model:
        print(f"model_card.json records selected_model='{model_card['selected_model']}', but "
              f"config.yaml's modeling.selected_model is currently '{cfg.modeling.selected_model}' "
              f"-- model_card.json is stale (left over from a run with a different config/model). "
              f"Rerun 11_train_final_model.py so the saved artifact matches the live config "
              f"before exporting.")
        sys.exit(1)

    card_baseline_flag = model_card.get("baseline_relative_features", False)
    if card_baseline_flag != cfg.modeling.baseline_relative_features:
        print(f"model_card.json was trained with baseline_relative_features="
              f"{card_baseline_flag}, but config.yaml's modeling.baseline_relative_features "
              f"is currently {cfg.modeling.baseline_relative_features} -- verifying against "
              f"wrongly-scaled test features would be meaningless. Rerun "
              f"11_train_final_model.py so the saved artifact matches the live config.")
        sys.exit(1)

    if model_card["selected_model"] != "mlp":
        print(f"model_card.json records selected_model='{model_card['selected_model']}', not 'mlp'.\n"
              "Genuine TFLite export isn't natively supported for sklearn models via "
              "tf.lite.TFLiteConverter (the tree-ensemble path, tensorflow_decision_forests, "
              "has no Windows pip wheel on this machine). See PLAN.md's \"Deployability\" "
              "section: either retrain a small MLP and check it's accuracy-comparable to "
              f"the '{model_card['selected_model']}' winner, or investigate an ONNX-based "
              "conversion path. Refusing to attempt a nonstandard/unsupported conversion.")
        sys.exit(1)

    keras_model = tf.keras.models.load_model(model_card["artifact_path"])
    print(f"Loaded {model_card['artifact_path']}")

    tflite_bytes = convert_to_tflite(keras_model, optimize=cfg.modeling.export.optimize)

    test_df = load_split(cfg, "test")
    if cfg.modeling.baseline_relative_features:
        test_df = to_baseline_relative(test_df, feature_cols=model_card["model_features"])
    X_test, _, _ = get_feature_label_arrays(test_df, feature_cols=model_card["model_features"])
    result = verify_matches(keras_model, tflite_bytes, X_test)

    print(f"\nVerification against {result.n_samples} held-out test samples:")
    print(f"  all_match={result.all_match}  n_mismatches={result.n_mismatches}  "
          f"max_abs_prob_diff={result.max_abs_prob_diff:.6f}")

    models_dir.mkdir(parents=True, exist_ok=True)
    tflite_path = models_dir / cfg.modeling.export.tflite_filename
    tflite_path.write_bytes(tflite_bytes)
    print(f"\nWrote {tflite_path} ({len(tflite_bytes) / 1024:.1f} KB)")

    meta = dict(
        model_features=model_card["model_features"],
        label_order=model_card["label_order"],
        source_model=model_card["artifact_path"],
        baseline_relative_features=card_baseline_flag,
        optimize=cfg.modeling.export.optimize,
        verification=dict(
            all_match=result.all_match, n_mismatches=result.n_mismatches,
            max_abs_prob_diff=result.max_abs_prob_diff, n_samples=result.n_samples,
        ),
    )
    meta_path = models_dir / cfg.modeling.export.metadata_filename
    meta_path.write_text(json.dumps(meta, indent=2))
    print(f"Wrote {meta_path}")

    out_dir = Path("outputs/reports")
    out_dir.mkdir(parents=True, exist_ok=True)
    report_lines = [
        "# TFLite Export Report (Phase 2)\n",
        f"Source model: `{model_card['artifact_path']}`",
        f"Exported: `{tflite_path}` ({len(tflite_bytes) / 1024:.1f} KB, "
        f"optimize={cfg.modeling.export.optimize})\n",
        "## Correctness verification\n",
        f"- Samples checked: {result.n_samples} (held-out `splits/test.csv`)",
        f"- All predicted classes match: **{result.all_match}**",
        f"- Mismatches: {result.n_mismatches}",
        f"- Max absolute softmax-probability drift: {result.max_abs_prob_diff:.6f}",
        f"- Feature order (must be matched exactly by any caller): {model_card['model_features']}",
        f"- Label order (output index 0/1/2): {model_card['label_order']}",
    ]
    if card_baseline_flag:
        report_lines.append(
            "\n**Deployment requirement**: features are baseline-relative (delta from the "
            "subject's own T1/resting mean). Any caller of this .tflite file must first "
            "collect a short resting-state calibration recording per user and subtract its "
            "per-feature mean before feeding live windows to the model -- this is not a "
            "one-shot cold-start predictor."
        )
    (out_dir / "tflite_export_report.md").write_text("\n".join(report_lines))
    print(f"Wrote {out_dir / 'tflite_export_report.md'}")

    if not result.all_match:
        print("\nFAILED: exported .tflite predictions do not match the source Keras model. "
              "Do not trust this file -- investigate before using it.")
        sys.exit(1)


if __name__ == "__main__":
    main()
