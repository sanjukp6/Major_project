"""TFLite conversion + correctness verification. Written as small, reusable functions so
the same code path is exercised by both the real export script (12_export_tflite.py) and
its unit test -- TFLite conversion can silently introduce numeric drift, so this is
actively checked, never assumed (same philosophy as pipeline.IncompleteTraceError)."""
from dataclasses import dataclass

import numpy as np
import tensorflow as tf


@dataclass
class VerificationResult:
    all_match: bool
    max_abs_prob_diff: float
    n_mismatches: int
    n_samples: int


def convert_to_tflite(keras_model: tf.keras.Model, optimize: bool = True) -> bytes:
    converter = tf.lite.TFLiteConverter.from_keras_model(keras_model)
    if optimize:
        converter.optimizations = [tf.lite.Optimize.DEFAULT]
    return converter.convert()


def verify_matches(keras_model: tf.keras.Model, tflite_bytes: bytes,
                    X_samples: np.ndarray) -> VerificationResult:
    keras_probs = keras_model.predict(X_samples, verbose=0)
    keras_classes = np.argmax(keras_probs, axis=1)

    interpreter = tf.lite.Interpreter(model_content=tflite_bytes)
    interpreter.allocate_tensors()
    input_detail = interpreter.get_input_details()[0]
    output_detail = interpreter.get_output_details()[0]

    tflite_probs = []
    for sample in X_samples:
        x = sample.reshape(1, -1).astype(input_detail["dtype"])
        interpreter.set_tensor(input_detail["index"], x)
        interpreter.invoke()
        tflite_probs.append(interpreter.get_tensor(output_detail["index"])[0])
    tflite_probs = np.array(tflite_probs)
    tflite_classes = np.argmax(tflite_probs, axis=1)

    matches = keras_classes == tflite_classes
    max_diff = float(np.max(np.abs(keras_probs - tflite_probs)))
    return VerificationResult(
        all_match=bool(matches.all()), max_abs_prob_diff=max_diff,
        n_mismatches=int((~matches).sum()), n_samples=int(len(X_samples)),
    )
