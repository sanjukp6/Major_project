"""Common manifest schema every dataset loader produces, so the rest of the pipeline
doesn't need to know which raw dataset a row came from."""
MANIFEST_COLUMNS = [
    "dataset", "subject_id", "task", "video_path",
    "fps", "duration_sec", "n_frames", "width", "height",
    "gt_signal_type", "gt_signal_path", "eda_signal_path",
    "self_report_pre", "self_report_post", "notes",
]


def empty_row(**overrides) -> dict:
    row = {c: None for c in MANIFEST_COLUMNS}
    row.update(overrides)
    return row
