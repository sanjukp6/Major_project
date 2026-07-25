"""Loads config/config.yaml into a nested, attribute-accessible Config object -- single
source of truth for paths and tunables, so nothing downstream hardcodes them."""
from pathlib import Path
from types import SimpleNamespace

import yaml


class Config(SimpleNamespace):
    def __getitem__(self, key):
        return getattr(self, key)


def _to_namespace(d: dict) -> Config:
    ns = Config()
    for k, v in d.items():
        setattr(ns, k, _to_namespace(v) if isinstance(v, dict) else v)
    return ns


def load_config(path: str | Path = "config/config.yaml") -> Config:
    path = Path(path)
    if not path.exists():
        raise FileNotFoundError(f"Config file not found: {path}")
    with open(path) as f:
        raw = yaml.safe_load(f)
    return _to_namespace(raw)
