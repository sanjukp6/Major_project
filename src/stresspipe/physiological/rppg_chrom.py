"""CHROM remote-PPG algorithm (de Haan & Jeanne, 2013). Substitute for the Presage SDK
specified in the original report, which we don't have a license for -- see README."""
import numpy as np

from stresspipe.physiological.signal_processing import bandpass_filter


def chrom_pulse_signal(rgb: np.ndarray, fps: float, band: tuple[float, float] = (0.7, 4.0), order: int = 3) -> np.ndarray:
    """rgb: (T,3) array of per-frame spatial-mean [R,G,B] over the skin ROI. Returns the
    filtered pulse signal S (same length as input, arbitrary units)."""
    r, g, b = rgb[:, 0], rgb[:, 1], rgb[:, 2]
    rn, gn, bn = r / r.mean(), g / g.mean(), b / b.mean()

    xs = 3 * rn - 2 * gn
    ys = 1.5 * rn + gn - 1.5 * bn

    xf = bandpass_filter(xs, fps, *band, order)
    yf = bandpass_filter(ys, fps, *band, order)

    std_yf = np.std(yf)
    alpha = np.std(xf) / std_yf if std_yf > 1e-12 else 0.0
    return xf - alpha * yf
