"""Single MediaPipe Face Mesh pass per video: produces one cached per-frame trace
(EAR values + skin-ROI RGB means) consumed by BOTH the behavioral and physiological paths,
so they always look at exactly the same frames and the expensive CV pass runs once."""
from dataclasses import dataclass, field
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np
import pandas as pd
from mediapipe.tasks.python import BaseOptions
from mediapipe.tasks.python.vision import (
    FaceLandmarker,
    FaceLandmarkerOptions,
    RunningMode,
)

from stresspipe.video_io import iter_frames, probe_video

# MediaPipe dropped the old mp.solutions.face_mesh API; the new Tasks API needs this model
# file downloaded once (see README) -- not bundled in the pip package.
DEFAULT_MODEL_PATH = Path(__file__).resolve().parents[2] / "models" / "face_landmarker.task"

# EAR eye corner/lid indices, MediaPipe 468-point mesh.
# Order: [outer_corner, top1, top2, inner_corner, bottom1, bottom2] (matches dlib's canonical 6-pt layout).
RIGHT_EYE_EAR_IDX = [33, 160, 158, 133, 153, 144]
LEFT_EYE_EAR_IDX = [362, 385, 387, 263, 373, 380]

# Skin ROI landmarks: forehead + both cheeks, avoiding eyes/brows/lips/nostrils.
FOREHEAD_IDX = [10, 338, 297, 332, 284, 251, 21, 54, 103, 67, 109]
LEFT_CHEEK_IDX = [50, 101, 118, 205, 187]
RIGHT_CHEEK_IDX = [280, 330, 347, 425, 411]
ROI_IDX = FOREHEAD_IDX + LEFT_CHEEK_IDX + RIGHT_CHEEK_IDX


@dataclass
class FaceMeshConfig:
    min_detection_confidence: float = 0.5
    min_tracking_confidence: float = 0.5
    model_path: Path = field(default_factory=lambda: DEFAULT_MODEL_PATH)


def _make_landmarker(cfg: FaceMeshConfig, running_mode: RunningMode) -> FaceLandmarker:
    options = FaceLandmarkerOptions(
        base_options=BaseOptions(model_asset_path=str(cfg.model_path)),
        running_mode=running_mode,
        num_faces=1,
        min_face_detection_confidence=cfg.min_detection_confidence,
        min_tracking_confidence=cfg.min_tracking_confidence,
    )
    return FaceLandmarker.create_from_options(options)


def _eye_points(landmarks, idx_list, width, height) -> np.ndarray:
    return np.array([(landmarks[i].x * width, landmarks[i].y * height) for i in idx_list])


def _roi_mask(landmarks, idx_list, width, height) -> np.ndarray:
    pts = np.array([(landmarks[i].x * width, landmarks[i].y * height) for i in idx_list], dtype=np.int32)
    hull = cv2.convexHull(pts)
    mask = np.zeros((height, width), dtype=np.uint8)
    cv2.fillConvexPoly(mask, hull, 255)
    return mask


def extract_traces_for_video(video_path: str | Path, cfg: FaceMeshConfig = FaceMeshConfig()) -> pd.DataFrame:
    """Returns one row per frame: frame_idx, timestamp_sec, face_detected, ear_left, ear_right,
    ear_avg, roi_r, roi_g, roi_b (NaN when face_detected is False)."""
    from stresspipe.behavioral.ear import eye_aspect_ratio  # local import avoids a circular import

    info = probe_video(video_path)
    rows = []
    with _make_landmarker(cfg, RunningMode.VIDEO) as landmarker:
        for frame_idx, frame_bgr in iter_frames(video_path):
            height, width = frame_bgr.shape[:2]
            rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
            mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb))
            timestamp_ms = int(frame_idx / info.fps * 1000)
            result = landmarker.detect_for_video(mp_image, timestamp_ms)

            if not result.face_landmarks:
                rows.append(
                    dict(frame_idx=frame_idx, face_detected=False, ear_left=np.nan, ear_right=np.nan,
                         ear_avg=np.nan, roi_r=np.nan, roi_g=np.nan, roi_b=np.nan)
                )
                continue

            landmarks = result.face_landmarks[0]
            ear_left = eye_aspect_ratio(_eye_points(landmarks, LEFT_EYE_EAR_IDX, width, height))
            ear_right = eye_aspect_ratio(_eye_points(landmarks, RIGHT_EYE_EAR_IDX, width, height))

            mask = _roi_mask(landmarks, ROI_IDX, width, height)
            roi_pixels = rgb[mask == 255]
            if roi_pixels.size == 0:
                roi_r = roi_g = roi_b = np.nan
            else:
                roi_r, roi_g, roi_b = roi_pixels.mean(axis=0)

            rows.append(
                dict(frame_idx=frame_idx, face_detected=True, ear_left=ear_left, ear_right=ear_right,
                     ear_avg=(ear_left + ear_right) / 2.0, roi_r=roi_r, roi_g=roi_g, roi_b=roi_b)
            )

    return pd.DataFrame(rows)


def save_landmark_overlay(video_path: str | Path, frame_idx: int, out_path: str | Path,
                           cfg: FaceMeshConfig = FaceMeshConfig()) -> None:
    """Debug helper: draws the EAR eye points and ROI hull on one frame so the index
    constants above can be visually confirmed before trusting anything downstream."""
    frame_bgr = None
    for idx, frame in iter_frames(video_path, start_frame=frame_idx, end_frame=frame_idx + 1):
        frame_bgr = frame
    if frame_bgr is None:
        raise ValueError(f"Could not read frame {frame_idx} from {video_path}")

    height, width = frame_bgr.shape[:2]
    rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb))

    with _make_landmarker(cfg, RunningMode.IMAGE) as landmarker:
        result = landmarker.detect(mp_image)

    if not result.face_landmarks:
        raise ValueError(f"No face detected in frame {frame_idx} of {video_path}")

    landmarks = result.face_landmarks[0]
    overlay = frame_bgr.copy()

    # all mesh points, faint
    for lm in landmarks:
        cv2.circle(overlay, (int(lm.x * width), int(lm.y * height)), 1, (80, 80, 80), -1)

    # ROI hull, green
    roi_mask = _roi_mask(landmarks, ROI_IDX, width, height)
    contours, _ = cv2.findContours(roi_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    cv2.drawContours(overlay, contours, -1, (0, 255, 0), 2)

    # eye points, red/blue
    for i in LEFT_EYE_EAR_IDX:
        cv2.circle(overlay, (int(landmarks[i].x * width), int(landmarks[i].y * height)), 3, (0, 0, 255), -1)
    for i in RIGHT_EYE_EAR_IDX:
        cv2.circle(overlay, (int(landmarks[i].x * width), int(landmarks[i].y * height)), 3, (255, 0, 0), -1)

    Path(out_path).parent.mkdir(parents=True, exist_ok=True)
    cv2.imwrite(str(out_path), overlay)
