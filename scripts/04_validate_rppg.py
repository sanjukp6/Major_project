"""Validates CHROM-derived HR against real contact BVP ground truth, per window, across
all subjects with available ground truth. Produces the accuracy evidence for the
Presage-SDK -> CHROM substitution decision."""
import logging
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import pandas as pd

from stresspipe.config import load_config
from stresspipe.datasets.ubfc_phys import discover
from stresspipe.pipeline import get_or_compute_trace
from stresspipe.face_mesh import FaceMeshConfig
from stresspipe.quality import subject_trust_summary
from stresspipe.validation.rppg_validate import validate_video, summarize

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger(__name__)


def main():
    cfg = load_config()
    manifest = discover(cfg.paths.raw_dir)

    face_cfg = FaceMeshConfig(
        min_detection_confidence=cfg.face_mesh.min_detection_confidence,
        min_tracking_confidence=cfg.face_mesh.min_tracking_confidence,
        model_path=Path(cfg.paths.model_path),
    )

    all_results = []
    for _, row in manifest.iterrows():
        if row.gt_signal_type != "bvp":
            continue
        try:
            trace = get_or_compute_trace(row.video_path, row.dataset, row.subject_id, row.task,
                                          cfg.paths.interim_dir, face_cfg, expected_n_frames=row.n_frames)
            all_results.extend(validate_video(row, trace, cfg))
        except Exception:  # noqa: BLE001 - one bad video must not abort the validation run
            logger.exception("Failed to validate %s / %s / %s", row.dataset, row.subject_id, row.task)

    results_df = pd.DataFrame(all_results)
    out_dir = Path("outputs/reports")
    out_dir.mkdir(parents=True, exist_ok=True)

    # Ground truth CSVs live inside the raw subject folder -- once that's deleted (see
    # PLAN.md's raw-video-retention policy), a subject can no longer be freshly
    # re-validated. Preserve their last-known validation windows rather than silently
    # dropping them, same reasoning as datasets/manifest.py.
    windows_path = out_dir / "rppg_validation_windows.csv"
    if windows_path.exists():
        old_results = pd.read_csv(windows_path)
        fresh_keys = set(zip(results_df.subject_id, results_df.task)) if len(results_df) else set()
        preserved = old_results[~old_results.apply(lambda r: (r.subject_id, r.task) in fresh_keys, axis=1)]
        if len(preserved):
            print(f"\nPreserving {len(preserved)} validation windows for subjects no longer "
                  f"freshly validatable (raw video deleted): {sorted(preserved.subject_id.unique())}")
            results_df = pd.concat([results_df, preserved], ignore_index=True)

    results_df.to_csv(windows_path, index=False)

    overall = summarize(results_df)
    print("Overall:", overall)

    print("\nPer subject:")
    for subject_id, group in results_df.groupby("subject_id"):
        print(f"  {subject_id}: {summarize(group)}")

    print("\nPer task:")
    for task, group in results_df.groupby("task"):
        print(f"  {task}: {summarize(group)}")

    trust = subject_trust_summary(results_df)
    trust.to_csv(out_dir / "subject_trust_flags.csv", index=False)
    print("\nSubject trust (ground-truth-based -- this is the authoritative signal for")
    print("deciding which subjects' rPPG/HRV features to trust in Phase 2):")
    print(trust.to_string(index=False))
    untrusted = trust.loc[~trust.trusted, "subject_id"].tolist()
    if untrusted:
        print(f"\nFLAGGED (not trusted): {untrusted} -- rPPG/HRV features suspect, "
              f"behavioral/blink features unaffected. Detector frozen; see PLAN.md for "
              f"re-evaluation criteria before touching peak-detection parameters.")

    with open(out_dir / "rppg_validation_report.md", "w") as f:
        f.write("# rPPG Validation Report (CHROM vs real BVP ground truth)\n\n")
        f.write(f"Overall: {overall}\n\n")
        f.write("## Per subject\n")
        for subject_id, group in results_df.groupby("subject_id"):
            f.write(f"- {subject_id}: {summarize(group)}\n")
        f.write("\n## Per task\n")
        for task, group in results_df.groupby("task"):
            f.write(f"- {task}: {summarize(group)}\n")
        f.write("\n## Subject trust flags (ground-truth-based)\n\n```\n")
        f.write(trust.to_string(index=False))
        f.write("\n```\n")
        if untrusted:
            f.write(f"\n**Flagged, not trusted for Phase 2 rPPG/HRV features:** {untrusted}\n")
    print(f"\nWrote {out_dir / 'rppg_validation_report.md'}")
    print(f"Wrote {out_dir / 'subject_trust_flags.csv'}")


if __name__ == "__main__":
    main()
