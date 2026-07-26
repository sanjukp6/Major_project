"""Runs the same face-mesh -> behavioral + CHROM/HRV feature extraction used by the main
dataset pipeline on an arbitrary standalone video (e.g. a personal recording), completely
outside the UBFC-Phys manifest/labeling machinery.

There is no contact-sensor ground truth for these videos, so this is NOT an accuracy check
(no MAE/RMSE) -- it's a plausibility/integration smoke test: does the pipeline run cleanly
on real-world (phone/webcam) footage, is the face detected reliably, does the estimated
heart rate/blink rate fall in a physiologically sane range.

Usage:
    python scripts/08_test_own_recording.py path/to/video1.mp4 [path/to/video2.mp4 ...]
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import pandas as pd

from stresspipe.behavioral.features import compute_behavioral_features
from stresspipe.config import load_config
from stresspipe.face_mesh import FaceMeshConfig, extract_traces_for_video
from stresspipe.physiological.hrv_features import compute_hrv_manual
from stresspipe.physiological.rppg_chrom import chrom_pulse_signal
from stresspipe.physiological.signal_processing import detect_peaks, rr_intervals_ms
from stresspipe.video_io import probe_video
from stresspipe.windowing import make_windows

MIN_VALID_FRAMES_FRAC = 0.5

# Sanity bands for the plausibility check -- not the same as the config's rppg min/max
# (those bound what the peak detector will even consider); these are what counts as a
# believable *result* for a normal adult at rest or mild exertion.
PLAUSIBLE_HR_BPM = (45, 160)
PLAUSIBLE_BLINK_PER_MIN = (5, 40)


def process_one(video_path: str, cfg, interim_dir: Path) -> pd.DataFrame:
    info = probe_video(video_path)
    print(f"\n{video_path}")
    print(f"  probed: fps={info.fps:.2f}  duration={info.duration_sec:.1f}s  "
          f"res={info.width}x{info.height}  frames={info.n_frames}")

    cache_path = interim_dir / f"{Path(video_path).stem}_trace.parquet"
    if cache_path.exists():
        trace = pd.read_parquet(cache_path)
        print(f"  using cached trace ({len(trace)} frames)")
    else:
        face_cfg = FaceMeshConfig(
            min_detection_confidence=cfg.face_mesh.min_detection_confidence,
            min_tracking_confidence=cfg.face_mesh.min_tracking_confidence,
            model_path=Path(cfg.paths.model_path),
        )
        print("  extracting face-mesh trace (this is the slow part)...")
        trace = extract_traces_for_video(video_path, face_cfg)
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        trace.to_parquet(cache_path)

    face_frac = trace["ear_avg"].notna().mean()
    print(f"  face detected in {face_frac:.1%} of frames")

    windows = make_windows(
        duration_sec=info.duration_sec, fps=info.fps,
        window_sec=cfg.windowing.window_sec, stride_sec=cfg.windowing.stride_sec,
        drop_last_partial=cfg.windowing.drop_last_partial,
    )
    if not windows:
        print(f"  WARNING: video too short for even one {cfg.windowing.window_sec:.0f}s "
              f"window -- no features produced. Record at least {cfg.windowing.window_sec:.0f}s.")
        return pd.DataFrame()

    out_rows = []
    for w in windows:
        window_trace = trace.iloc[w.start_frame:w.end_frame]
        n_frames = len(window_trace)
        if n_frames == 0:
            continue

        behavioral = compute_behavioral_features(
            window_trace["ear_avg"].values, info.fps, w.end_sec - w.start_sec,
            ear_threshold=cfg.ear.threshold, min_consec_sec=cfg.ear.min_consec_sec,
        )

        valid = window_trace.dropna(subset=["roi_r", "roi_g", "roi_b"])
        if len(valid) < MIN_VALID_FRAMES_FRAC * n_frames:
            hrv = dict(mean_hr_bpm=None, sdnn_ms=None, rmssd_ms=None, pnn50_pct=None,
                       lf_power=None, hf_power=None, lf_hf_ratio=None,
                       hrv_freq_domain_reliable=False, n_peaks_detected=0)
        else:
            rgb = valid[["roi_r", "roi_g", "roi_b"]].values
            pulse = chrom_pulse_signal(rgb, info.fps, band=(cfg.rppg.band_low_hz, cfg.rppg.band_high_hz),
                                        order=cfg.rppg.filter_order)
            peaks = detect_peaks(pulse, info.fps, cfg.rppg.min_hr_bpm, cfg.rppg.max_hr_bpm)
            rr = rr_intervals_ms(peaks, info.fps)
            hrv = compute_hrv_manual(rr, window_sec=w.end_sec - w.start_sec)

        out_rows.append(dict(
            video=Path(video_path).name, window_idx=w.window_idx,
            window_start_sec=w.start_sec, window_end_sec=w.end_sec,
            **behavioral, **hrv,
        ))

    return pd.DataFrame(out_rows)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)

    cfg = load_config()
    interim_dir = Path(cfg.paths.interim_dir) / "own_recordings"

    all_results = [process_one(v, cfg, interim_dir) for v in sys.argv[1:]]
    results = pd.concat(all_results, ignore_index=True) if all_results else pd.DataFrame()

    out_dir = Path("outputs/reports")
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / "own_recording_test.csv"
    results.to_csv(out_path, index=False)
    print(f"\nWrote {out_path}")

    if results.empty:
        print("No windows produced -- nothing to report.")
        return

    print("\n" + "=" * 70)
    print("PLAUSIBILITY CHECK (no ground truth available -- this is NOT an accuracy score)")
    print("=" * 70)
    for _, row in results.iterrows():
        hr = row["mean_hr_bpm"]
        blink = row["blink_rate_per_min"]
        flags = []
        if hr is None or pd.isna(hr):
            flags.append("HR: not computed (too few valid frames)")
        elif not (PLAUSIBLE_HR_BPM[0] <= hr <= PLAUSIBLE_HR_BPM[1]):
            flags.append(f"HR {hr:.0f}bpm outside plausible range {PLAUSIBLE_HR_BPM}")
        if not (PLAUSIBLE_BLINK_PER_MIN[0] <= blink <= PLAUSIBLE_BLINK_PER_MIN[1]):
            flags.append(f"blink rate {blink:.1f}/min outside plausible range {PLAUSIBLE_BLINK_PER_MIN}")

        status = "OK" if not flags else "CHECK"
        hr_str = f"{hr:.1f}bpm" if hr is not None and not pd.isna(hr) else "n/a"
        print(f"  [{status}] {row['video']} window {row['window_idx']} "
              f"({row['window_start_sec']:.0f}-{row['window_end_sec']:.0f}s): "
              f"HR={hr_str}  blink_rate={blink:.1f}/min  "
              f"face_detected={row['frac_frames_face_detected']:.1%}")
        for f in flags:
            print(f"         -> {f}")


if __name__ == "__main__":
    main()
