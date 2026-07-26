import pandas as pd

from stresspipe.datasets.manifest import build_manifest


def _row(subject_id, task, n_frames=100):
    return dict(dataset="ubfc_phys", subject_id=subject_id, task=task, video_path="x.avi",
                fps=30.0, duration_sec=n_frames / 30.0, n_frames=n_frames, width=1024, height=1024,
                gt_signal_type="bvp", gt_signal_path="gt.csv", eda_signal_path=None,
                self_report_pre=1.0, self_report_post=2.0, notes="")


def test_fresh_discovery_used_when_available(tmp_path):
    manifest_path = tmp_path / "manifest.csv"

    def discover_fn(raw_dir):
        return pd.DataFrame([_row("s1", "T1")])

    result = build_manifest("raw", "interim", str(manifest_path), discover_fn)
    assert len(result) == 1
    assert result.iloc[0].subject_id == "s1"
    assert manifest_path.exists()


def test_preserves_row_when_raw_video_gone_but_trace_complete(tmp_path):
    manifest_path = tmp_path / "manifest.csv"
    interim_dir = tmp_path / "interim" / "ubfc_phys"
    interim_dir.mkdir(parents=True)

    # Run 1: s1 discovered fresh, manifest persisted
    def discover_with_s1(raw_dir):
        return pd.DataFrame([_row("s1", "T1", n_frames=100)])

    build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_with_s1)

    # Simulate a complete cached trace for s1/T1
    pd.DataFrame({"frame_idx": range(100)}).to_parquet(interim_dir / "s1_T1_trace.parquet")

    # Run 2: s1's raw video is "gone" (discover finds nothing), but trace is complete
    def discover_empty(raw_dir):
        return pd.DataFrame(columns=[c for c in _row("s1", "T1").keys()])

    result = build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_empty)
    assert len(result) == 1
    assert result.iloc[0].subject_id == "s1"
    assert "preserved manifest entry" in result.iloc[0].notes


def test_drops_row_when_trace_also_missing(tmp_path):
    manifest_path = tmp_path / "manifest.csv"

    def discover_with_s1(raw_dir):
        return pd.DataFrame([_row("s1", "T1")])

    build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_with_s1)

    def discover_empty(raw_dir):
        return pd.DataFrame(columns=[c for c in _row("s1", "T1").keys()])

    # No trace file exists this time either -- s1 should be dropped, not fabricated
    result = build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_empty)
    assert len(result) == 0


def test_fresh_and_preserved_combine_without_duplication(tmp_path):
    manifest_path = tmp_path / "manifest.csv"
    interim_dir = tmp_path / "interim" / "ubfc_phys"
    interim_dir.mkdir(parents=True)

    def discover_both(raw_dir):
        return pd.DataFrame([_row("s1", "T1"), _row("s2", "T1")])

    build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_both)
    pd.DataFrame({"frame_idx": range(100)}).to_parquet(interim_dir / "s1_T1_trace.parquet")

    # s1's video is now gone, s2's is still there
    def discover_s2_only(raw_dir):
        return pd.DataFrame([_row("s2", "T1")])

    result = build_manifest("raw", str(tmp_path / "interim"), str(manifest_path), discover_s2_only)
    assert sorted(result.subject_id) == ["s1", "s2"]
