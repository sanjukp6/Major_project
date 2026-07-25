from stresspipe.windowing import make_windows


def test_windows_cover_full_180s_video_no_overlap():
    windows = make_windows(duration_sec=180.0, fps=35.0, window_sec=60.0, stride_sec=60.0)
    assert len(windows) == 3
    assert windows[0].start_sec == 0.0
    assert windows[0].end_sec == 60.0
    assert windows[-1].end_sec == 180.0


def test_windows_with_overlap():
    windows = make_windows(duration_sec=180.0, fps=35.0, window_sec=60.0, stride_sec=30.0)
    # starts at 0, 30, 60, 90, 120 -- 120+60=180 fits exactly, so 5 windows
    assert len(windows) == 5
    assert windows[1].start_sec == 30.0
    assert windows[1].end_sec == 90.0


def test_windows_drop_last_partial():
    # 100s duration, 60s window, 60s stride -> only one full window fits, remainder dropped
    windows = make_windows(duration_sec=100.0, fps=35.0, window_sec=60.0, stride_sec=60.0, drop_last_partial=True)
    assert len(windows) == 1
    assert windows[0].end_sec == 60.0


def test_windows_keep_last_partial():
    windows = make_windows(duration_sec=100.0, fps=35.0, window_sec=60.0, stride_sec=60.0, drop_last_partial=False)
    assert len(windows) == 2
    assert windows[1].start_sec == 60.0
    assert windows[1].end_sec == 100.0  # truncated, not a full 60s


def test_window_frame_indices_match_fps():
    windows = make_windows(duration_sec=60.0, fps=35.0, window_sec=60.0, stride_sec=60.0)
    assert windows[0].start_frame == 0
    assert windows[0].end_frame == round(60.0 * 35.0)
