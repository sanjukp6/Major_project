"""Video probing and frame iteration. The only module that opens cv2.VideoCapture directly,
so everything downstream works with frames/arrays and is easy to test with synthetic data."""
from dataclasses import dataclass
from pathlib import Path
from typing import Iterator

import cv2
import numpy as np


@dataclass
class VideoInfo:
    fps: float
    n_frames: int
    duration_sec: float
    width: int
    height: int


def probe_video(path: str | Path) -> VideoInfo:
    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        raise IOError(f"Could not open video: {path}")
    try:
        fps = cap.get(cv2.CAP_PROP_FPS)
        n_frames = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
        width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    finally:
        cap.release()

    if not fps or fps <= 0 or n_frames <= 0:
        raise IOError(f"Video probe returned implausible values for {path}: fps={fps}, n_frames={n_frames}")

    duration_sec = n_frames / fps
    return VideoInfo(fps=fps, n_frames=n_frames, duration_sec=duration_sec, width=width, height=height)


def iter_frames(
    path: str | Path, start_frame: int = 0, end_frame: int | None = None
) -> Iterator[tuple[int, np.ndarray]]:
    """Yields (frame_idx, BGR frame) for frame_idx in [start_frame, end_frame)."""
    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        raise IOError(f"Could not open video: {path}")
    try:
        if start_frame > 0:
            cap.set(cv2.CAP_PROP_POS_FRAMES, start_frame)
        idx = start_frame
        while end_frame is None or idx < end_frame:
            ok, frame = cap.read()
            if not ok:
                break
            yield idx, frame
            idx += 1
    finally:
        cap.release()
