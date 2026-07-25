import numpy as np

from stresspipe.behavioral.ear import eye_aspect_ratio


def test_ear_high_for_open_eye():
    # outer, top1, top2, inner, bottom1, bottom2 -- wide vertical gap relative to horizontal
    pts = np.array([[0, 5], [3, 0], [7, 0], [10, 5], [7, 10], [3, 10]], dtype=float)
    ear = eye_aspect_ratio(pts)
    assert ear > 0.3


def test_ear_low_for_closed_eye():
    pts = np.array([[0, 5], [3, 4.9], [7, 4.9], [10, 5], [7, 5.1], [3, 5.1]], dtype=float)
    ear = eye_aspect_ratio(pts)
    assert ear < 0.05


def test_ear_open_greater_than_closed():
    open_pts = np.array([[0, 5], [3, 0], [7, 0], [10, 5], [7, 10], [3, 10]], dtype=float)
    closed_pts = np.array([[0, 5], [3, 4.9], [7, 4.9], [10, 5], [7, 5.1], [3, 5.1]], dtype=float)
    assert eye_aspect_ratio(open_pts) > eye_aspect_ratio(closed_pts)
