"""Main batch pipeline: manifest row -> cached per-frame trace -> windows -> fused
behavioral+physiological features -> labeled rows. One bad video is logged and skipped,
never aborts the batch."""
import logging
from pathlib import Path

import pandas as pd

from stresspipe.behavioral.features import compute_behavioral_features
from stresspipe.config import Config
from stresspipe.face_mesh import FaceMeshConfig, extract_traces_for_video
from stresspipe.physiological.hrv_features import compute_hrv_manual
from stresspipe.physiological.rppg_chrom import chrom_pulse_signal
from stresspipe.physiological.signal_processing import detect_peaks, rr_intervals_ms
from stresspipe.windowing import make_windows

logger = logging.getLogger(__name__)

MIN_VALID_FRAMES_FRAC = 0.5  # window dropped if less than half its frames have a detected face

# Under memory pressure, OpenCV's cap.read() can return "no more frames" WITHOUT raising an
# exception -- our frame-reading loop then exits normally, believing the video just ended,
# and would silently cache a truncated trace as if it were complete. Caught this happening
# for real (s9/T2 at 4.4% of expected frames, s10/T2 at 61%) with zero error logged. This
# tolerance guards against ever trusting/caching a truncated trace again.
MIN_FRAME_COUNT_FRAC = 0.98


class IncompleteTraceError(RuntimeError):
    pass


def _trace_cache_path(interim_dir: Path, dataset: str, subject_id: str, task: str) -> Path:
    return Path(interim_dir) / dataset / f"{subject_id}_{task}_trace.parquet"


def get_or_compute_trace(video_path: str, dataset: str, subject_id: str, task: str,
                          interim_dir: str, face_cfg: FaceMeshConfig,
                          expected_n_frames: int | None = None) -> pd.DataFrame:
    cache_path = _trace_cache_path(interim_dir, dataset, subject_id, task)
    if cache_path.exists():
        trace = pd.read_parquet(cache_path)
        if expected_n_frames and len(trace) < MIN_FRAME_COUNT_FRAC * expected_n_frames:
            logger.warning("Cached trace %s is truncated (%d/%d frames) -- recomputing",
                            cache_path, len(trace), expected_n_frames)
        else:
            return trace

    trace = extract_traces_for_video(video_path, face_cfg)

    if expected_n_frames and len(trace) < MIN_FRAME_COUNT_FRAC * expected_n_frames:
        raise IncompleteTraceError(
            f"{video_path}: only read {len(trace)}/{expected_n_frames} frames "
            f"({len(trace) / expected_n_frames:.1%}) -- refusing to cache a truncated trace"
        )

    cache_path.parent.mkdir(parents=True, exist_ok=True)
    trace.to_parquet(cache_path)
    return trace


def process_video_row(row: pd.Series, cfg: Config) -> list[dict]:
    face_cfg = FaceMeshConfig(
        min_detection_confidence=cfg.face_mesh.min_detection_confidence,
        min_tracking_confidence=cfg.face_mesh.min_tracking_confidence,
        model_path=Path(cfg.paths.model_path),
    )
    trace = get_or_compute_trace(
        row.video_path, row.dataset, row.subject_id, row.task, cfg.paths.interim_dir, face_cfg,
        expected_n_frames=row.n_frames,
    )

    windows = make_windows(
        duration_sec=row.duration_sec, fps=row.fps,
        window_sec=cfg.windowing.window_sec, stride_sec=cfg.windowing.stride_sec,
        drop_last_partial=cfg.windowing.drop_last_partial,
    )

    out_rows = []
    for w in windows:
        window_trace = trace.iloc[w.start_frame:w.end_frame]
        n_frames = len(window_trace)
        if n_frames == 0:
            continue

        behavioral = compute_behavioral_features(
            window_trace["ear_avg"].values, row.fps, w.end_sec - w.start_sec,
            ear_threshold=cfg.ear.threshold, min_consec_sec=cfg.ear.min_consec_sec,
        )

        roi = window_trace[["roi_r", "roi_g", "roi_b"]]
        n_valid = roi.notna().all(axis=1).sum()
        if n_valid < MIN_VALID_FRAMES_FRAC * n_frames:
            hrv = dict(mean_hr_bpm=None, sdnn_ms=None, rmssd_ms=None, pnn50_pct=None,
                       lf_power=None, hf_power=None, lf_hf_ratio=None,
                       hrv_freq_domain_reliable=False, n_peaks_detected=0)
        else:
            # Interpolate across face-tracking-loss gaps instead of dropping those frames
            # outright. Dropping compacts the array, so any window with *scattered*
            # (non-trailing) gaps ends up with fewer samples than row.fps * window_sec
            # implies -- chrom_pulse_signal/detect_peaks both assume uniform sampling at
            # row.fps, so a compacted array silently desyncs their timing math. A
            # synthetic repro confirmed this can cause ~14bpm HR error at 15% scattered
            # drops (below this function's 50% cutoff, so not excluded outright).
            # Interpolating keeps the array's length/timing intact; linear interpolation
            # is reasonable since the physiological signal is smooth over brief dropouts.
            rgb = roi.interpolate(method="linear", limit_direction="both").values
            pulse = chrom_pulse_signal(rgb, row.fps, band=(cfg.rppg.band_low_hz, cfg.rppg.band_high_hz),
                                        order=cfg.rppg.filter_order)
            peaks = detect_peaks(pulse, row.fps, cfg.rppg.min_hr_bpm, cfg.rppg.max_hr_bpm)
            rr = rr_intervals_ms(peaks, row.fps)
            hrv = compute_hrv_manual(rr, window_sec=w.end_sec - w.start_sec)

        out_rows.append(dict(
            dataset=row.dataset, subject_id=row.subject_id, task=row.task,
            window_idx=w.window_idx, window_start_sec=w.start_sec, window_end_sec=w.end_sec,
            video_path=row.video_path, fps=row.fps,
            self_report_pre=row.self_report_pre, self_report_post=row.self_report_post,
            **behavioral, **hrv,
        ))
    return out_rows


def run_pipeline(manifest: pd.DataFrame, cfg: Config) -> pd.DataFrame:
    all_rows = []
    for _, row in manifest.iterrows():
        try:
            all_rows.extend(process_video_row(row, cfg))
        except Exception:  # noqa: BLE001 - one bad video must not abort the batch
            logger.exception("Failed to process %s / %s / %s", row.dataset, row.subject_id, row.task)
    return pd.DataFrame(all_rows)
