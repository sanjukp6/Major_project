"""Four Round-1 model candidates -- Logistic Regression, Random Forest, SVM, and a small
MLP -- all StandardScaler-fused per the report's specified "Standard Scalar Technique",
all left at simple/default hyperparameters (no tuning yet, see PLAN.md). A consistent
fit/predict interface across all four lets evaluate.py treat them uniformly."""
import time

import numpy as np
import tensorflow as tf
from sklearn.ensemble import RandomForestClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from sklearn.svm import SVC
from sklearn.utils.class_weight import compute_class_weight

from stresspipe.config import Config
from stresspipe.modeling.features import LABEL_ORDER


def build_logistic_regression(cfg: Config) -> Pipeline:
    return Pipeline([
        ("scaler", StandardScaler()),
        ("clf", LogisticRegression(max_iter=cfg.modeling.logistic_regression.max_iter,
                                    random_state=cfg.modeling.seed)),
    ])


def build_random_forest(cfg: Config) -> Pipeline:
    rf_cfg = cfg.modeling.random_forest
    return Pipeline([
        ("scaler", StandardScaler()),
        ("clf", RandomForestClassifier(n_estimators=rf_cfg.n_estimators, max_depth=rf_cfg.max_depth,
                                        min_samples_leaf=rf_cfg.min_samples_leaf,
                                        random_state=cfg.modeling.seed)),
    ])


def build_svm(cfg: Config) -> Pipeline:
    svm_cfg = cfg.modeling.svm
    return Pipeline([
        ("scaler", StandardScaler()),
        ("clf", SVC(kernel=svm_cfg.kernel, C=svm_cfg.C, gamma=svm_cfg.gamma,
                     random_state=cfg.modeling.seed)),
    ])


def resolve_class_weight(mlp_cfg: Config, y: np.ndarray) -> dict | None:
    """Returns a {class_label: weight} dict for Keras' fit(class_weight=...), or None if
    class weighting is off. Pulled out of KerasMLPClassifier.fit so it's unit-testable
    without a real training run."""
    if getattr(mlp_cfg, "class_weight", None) != "balanced":
        return None
    classes = np.unique(y)
    weights = compute_class_weight("balanced", classes=classes, y=y)
    return dict(zip(classes.tolist(), weights.tolist()))


class KerasMLPClassifier:
    """Wraps a small Keras MLP behind an sklearn-like fit/predict/predict_proba interface
    so evaluate.py can treat all four candidates uniformly. The StandardScaler's fitted
    mean_/scale_ are baked directly into a Normalization layer's fixed weights (not a
    separate scaler object) -- this is what makes the eventual exported .tflite file
    fully self-contained: feed raw feature values, get a softmax back."""

    def __init__(self, cfg: Config):
        self.cfg = cfg
        self.model: tf.keras.Model | None = None

    def fit(self, X: np.ndarray, y: np.ndarray, X_val: np.ndarray | None = None,
            y_val: np.ndarray | None = None, seed: int | None = None) -> "KerasMLPClassifier":
        mlp_cfg = self.cfg.modeling.mlp
        seed = self.cfg.modeling.seed if seed is None else seed
        tf.random.set_seed(seed)

        class_weight = resolve_class_weight(mlp_cfg, y)

        mean = X.mean(axis=0)
        variance = X.var(axis=0)

        self.model = tf.keras.Sequential([
            tf.keras.layers.Input(shape=(X.shape[1],)),
            tf.keras.layers.Normalization(mean=mean, variance=variance),
            tf.keras.layers.Dense(mlp_cfg.hidden_units[0], activation="relu"),
            tf.keras.layers.Dropout(mlp_cfg.dropout),
            tf.keras.layers.Dense(mlp_cfg.hidden_units[1], activation="relu"),
            tf.keras.layers.Dense(len(LABEL_ORDER), activation="softmax"),
        ])
        self.model.compile(
            optimizer=tf.keras.optimizers.Adam(learning_rate=mlp_cfg.learning_rate),
            loss="sparse_categorical_crossentropy", metrics=["accuracy"],
        )

        callbacks = []
        if X_val is not None and y_val is not None:
            validation_data = (X_val, y_val)
            callbacks.append(tf.keras.callbacks.EarlyStopping(
                monitor="val_loss", patience=mlp_cfg.early_stopping_patience,
                restore_best_weights=True,
            ))
        else:
            # No caller-provided validation split (e.g. inside a CV fold) -- carve a small
            # internal split purely for early-stopping's sake. This can let a handful of a
            # subject's rows land in both the internal train/val halves, which is a mild
            # simplification acceptable here since it only affects *training duration*
            # (when to stop), not which rows the fold's actual held-out evaluation uses.
            n_val = max(1, int(0.15 * len(X)))
            rng = np.random.RandomState(seed)
            val_idx = rng.choice(len(X), size=n_val, replace=False)
            mask = np.zeros(len(X), dtype=bool)
            mask[val_idx] = True
            validation_data = (X[mask], y[mask])
            X, y = X[~mask], y[~mask]
            callbacks.append(tf.keras.callbacks.EarlyStopping(
                monitor="val_loss", patience=mlp_cfg.early_stopping_patience,
                restore_best_weights=True,
            ))

        self.model.fit(X, y, validation_data=validation_data, epochs=mlp_cfg.epochs,
                        batch_size=mlp_cfg.batch_size, callbacks=callbacks,
                        class_weight=class_weight, verbose=0)
        return self

    def predict_proba(self, X: np.ndarray) -> np.ndarray:
        return self.model.predict(X, verbose=0)

    def predict(self, X: np.ndarray) -> np.ndarray:
        return np.argmax(self.predict_proba(X), axis=1)

    def count_params(self) -> int:
        return self.model.count_params()


CANDIDATE_BUILDERS = {
    "logistic_regression": build_logistic_regression,
    "random_forest": build_random_forest,
    "svm": build_svm,
    "mlp": lambda cfg: KerasMLPClassifier(cfg),
}


def train_candidate(name: str, X_train: np.ndarray, y_train: np.ndarray, cfg: Config,
                     X_val: np.ndarray | None = None, y_val: np.ndarray | None = None,
                     seed: int | None = None):
    """Builds and fits one candidate by name, returning (fitted_model, fit_seconds).
    `seed` only affects the mlp candidate (weight init + internal split RNG); sklearn
    candidates always use cfg.modeling.seed, since re-seeding them isn't part of the
    seed-trial search in 11_train_final_model.py."""
    if name not in CANDIDATE_BUILDERS:
        raise ValueError(
            f"Unknown model candidate '{name}' -- must be one of {sorted(CANDIDATE_BUILDERS)}. "
            f"Check config.yaml's modeling.candidates/selected_model for a typo."
        )
    model = CANDIDATE_BUILDERS[name](cfg)
    start = time.perf_counter()
    if name == "mlp":
        model.fit(X_train, y_train, X_val=X_val, y_val=y_val, seed=seed)
    else:
        model.fit(X_train, y_train)
    fit_seconds = time.perf_counter() - start
    return model, fit_seconds
