from unittest.mock import patch

import pandas as pd
import pytest

from stresspipe.face_mesh import FaceMeshConfig
from stresspipe.pipeline import IncompleteTraceError, get_or_compute_trace


def _fake_trace(n_rows: int) -> pd.DataFrame:
    return pd.DataFrame({
        "frame_idx": range(n_rows), "face_detected": [True] * n_rows,
        "ear_avg": [0.2] * n_rows, "roi_r": [140.0] * n_rows,
        "roi_g": [100.0] * n_rows, "roi_b": [90.0] * n_rows,
    })


def test_refuses_to_cache_truncated_trace(tmp_path):
    # Simulates the real failure: OpenCV silently returns fewer frames than expected
    # under memory pressure, without raising -- must not be cached as if complete.
    with patch("stresspipe.pipeline.extract_traces_for_video", return_value=_fake_trace(100)):
        with pytest.raises(IncompleteTraceError):
            get_or_compute_trace(
                "fake.avi", "ubfc_phys", "s1", "T1", str(tmp_path), FaceMeshConfig(),
                expected_n_frames=6325,
            )
    assert not (tmp_path / "ubfc_phys" / "s1_T1_trace.parquet").exists()


def test_accepts_complete_trace(tmp_path):
    with patch("stresspipe.pipeline.extract_traces_for_video", return_value=_fake_trace(6320)):
        trace = get_or_compute_trace(
            "fake.avi", "ubfc_phys", "s1", "T1", str(tmp_path), FaceMeshConfig(),
            expected_n_frames=6325,
        )
    assert len(trace) == 6320
    assert (tmp_path / "ubfc_phys" / "s1_T1_trace.parquet").exists()


def test_recomputes_when_existing_cache_is_truncated(tmp_path):
    cache_dir = tmp_path / "ubfc_phys"
    cache_dir.mkdir()
    _fake_trace(100).to_parquet(cache_dir / "s1_T1_trace.parquet")  # stale truncated cache

    with patch("stresspipe.pipeline.extract_traces_for_video", return_value=_fake_trace(6325)) as mock_extract:
        trace = get_or_compute_trace(
            "fake.avi", "ubfc_phys", "s1", "T1", str(tmp_path), FaceMeshConfig(),
            expected_n_frames=6325,
        )
    mock_extract.assert_called_once()
    assert len(trace) == 6325
