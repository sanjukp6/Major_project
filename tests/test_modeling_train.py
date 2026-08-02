from types import SimpleNamespace

import numpy as np

from stresspipe.modeling.train import KerasMLPClassifier, resolve_class_weight


def _fake_cfg(mlp_epochs=30, class_weight=None) -> SimpleNamespace:
    return SimpleNamespace(
        modeling=SimpleNamespace(
            seed=42,
            mlp=SimpleNamespace(hidden_units=[8, 4], dropout=0.1, epochs=mlp_epochs,
                                 batch_size=8, early_stopping_patience=10, learning_rate=0.02,
                                 class_weight=class_weight),
        )
    )


def test_resolve_class_weight_none_when_not_balanced():
    mlp_cfg = SimpleNamespace(class_weight=None)
    y = np.array([0, 0, 0, 1, 2])
    assert resolve_class_weight(mlp_cfg, y) is None


def test_resolve_class_weight_none_when_attr_missing():
    # Regression test: existing configs/tests built before class_weight existed shouldn't
    # crash -- getattr default, not a hard requirement on the attribute being present.
    mlp_cfg = SimpleNamespace()
    y = np.array([0, 0, 1])
    assert resolve_class_weight(mlp_cfg, y) is None


def test_resolve_class_weight_balanced_favors_minority_class():
    mlp_cfg = SimpleNamespace(class_weight="balanced")
    # class 2 is a small minority (1/10 rows) -- balanced weighting must penalize missing
    # it more heavily than the majority class 0.
    y = np.array([0] * 7 + [1] * 2 + [2] * 1)
    weights = resolve_class_weight(mlp_cfg, y)
    assert weights[2] > weights[1] > weights[0]


def test_keras_mlp_fit_accepts_seed_override_and_varies_by_seed():
    # TF doesn't guarantee bit-for-bit reproducibility across separate model instances even
    # with the same seed (CPU op nondeterminism), so this doesn't assert same-seed equality --
    # only what the seed-trial search in 11_train_final_model.py actually relies on: that
    # the `seed` param is honored (doesn't crash, is threaded through) and that different
    # seeds are capable of producing different trained models.
    rng = np.random.RandomState(0)
    X = rng.normal(size=(60, 4)).astype("float32")
    y = rng.randint(0, 3, size=60)

    seeds_and_preds = []
    for seed in [7, 8, 9]:
        model = KerasMLPClassifier(_fake_cfg()).fit(X, y, seed=seed)
        seeds_and_preds.append(model.predict(X))

    assert not all(np.array_equal(seeds_and_preds[0], p) for p in seeds_and_preds[1:])


def test_keras_mlp_fit_with_balanced_class_weight_does_not_crash():
    rng = np.random.RandomState(1)
    X = rng.normal(size=(60, 4)).astype("float32")
    y = np.array([0] * 40 + [1] * 15 + [2] * 5)
    model = KerasMLPClassifier(_fake_cfg(class_weight="balanced")).fit(X, y, seed=1)
    preds = model.predict(X)
    assert preds.shape == (60,)
