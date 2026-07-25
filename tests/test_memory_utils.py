from stresspipe.memory_utils import get_memory_status


def test_get_memory_status_returns_sane_values():
    status = get_memory_status()
    assert set(status.keys()) == {"percent_used", "avail_phys_gb", "avail_commit_gb"}
    assert 0 <= status["percent_used"] <= 100
    assert status["avail_phys_gb"] >= 0
    assert status["avail_commit_gb"] >= 0
