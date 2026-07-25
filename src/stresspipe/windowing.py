"""Segments a video's duration into fixed-length windows (default 60s, matching the deployed
app's capture duration), with configurable stride so windows can overlap."""
from dataclasses import dataclass

import numpy as np


@dataclass
class WindowSpec:
    window_idx: int
    start_sec: float
    end_sec: float
    start_frame: int
    end_frame: int


def make_windows(duration_sec: float, fps: float, window_sec: float = 60.0,
                  stride_sec: float = 30.0, drop_last_partial: bool = True) -> list[WindowSpec]:
    if drop_last_partial:
        starts = np.arange(0, duration_sec - window_sec + 1e-9, stride_sec)
    else:
        starts = np.arange(0, duration_sec, stride_sec)

    windows = []
    for i, start in enumerate(starts):
        end = min(start + window_sec, duration_sec)
        if end <= start:
            continue
        windows.append(
            WindowSpec(
                window_idx=i, start_sec=float(start), end_sec=float(end),
                start_frame=int(round(start * fps)), end_frame=int(round(end * fps)),
            )
        )
    return windows
