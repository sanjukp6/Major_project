"""Eye Aspect Ratio (Soukupova & Cech, 2016)."""
import numpy as np


def eye_aspect_ratio(pts: np.ndarray) -> float:
    """pts: (6,2) array ordered [outer_corner, top1, top2, inner_corner, bottom1, bottom2].
    EAR = (||top1-bottom2|| + ||top2-bottom1||) / (2 * ||outer-inner||)."""
    vertical = np.linalg.norm(pts[1] - pts[5]) + np.linalg.norm(pts[2] - pts[4])
    horizontal = np.linalg.norm(pts[0] - pts[3])
    return vertical / (2.0 * horizontal)
