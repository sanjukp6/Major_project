import numpy as np
import tensorflow as tf

from stresspipe.modeling.export_tflite import convert_to_tflite, verify_matches


def _toy_keras_model(input_dim: int = 4, n_classes: int = 3) -> tf.keras.Model:
    tf.random.set_seed(0)
    model = tf.keras.Sequential([
        tf.keras.layers.Input(shape=(input_dim,)),
        tf.keras.layers.Dense(8, activation="relu"),
        tf.keras.layers.Dense(n_classes, activation="softmax"),
    ])
    model.compile(optimizer="adam", loss="sparse_categorical_crossentropy")
    # A handful of fit steps so weights aren't all-default/degenerate.
    rng = np.random.RandomState(0)
    X = rng.normal(size=(40, input_dim)).astype("float32")
    y = rng.randint(0, n_classes, size=40)
    model.fit(X, y, epochs=3, batch_size=8, verbose=0)
    return model


def test_tflite_export_matches_keras_predictions_on_toy_model():
    model = _toy_keras_model()
    rng = np.random.RandomState(1)
    X_samples = rng.normal(size=(10, 4)).astype("float32")

    tflite_bytes = convert_to_tflite(model, optimize=True)
    result = verify_matches(model, tflite_bytes, X_samples)

    assert result.all_match is True
    assert result.n_mismatches == 0
    assert result.n_samples == 10
    assert result.max_abs_prob_diff < 1e-3
