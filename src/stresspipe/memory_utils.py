"""Windows memory status via ctypes' GlobalMemoryStatusEx -- the same API Task Manager
uses, no extra dependency needed. Exists because this machine has only ~7.3GB RAM and
video processing can OOM; see PLAN.md's memory-pressure writeup for the incident that
motivated this."""
import ctypes


class _MEMORYSTATUSEX(ctypes.Structure):
    _fields_ = [
        ("dwLength", ctypes.c_ulong),
        ("dwMemoryLoad", ctypes.c_ulong),
        ("ullTotalPhys", ctypes.c_ulonglong),
        ("ullAvailPhys", ctypes.c_ulonglong),
        ("ullTotalPageFile", ctypes.c_ulonglong),
        ("ullAvailPageFile", ctypes.c_ulonglong),
        ("ullTotalVirtual", ctypes.c_ulonglong),
        ("ullAvailVirtual", ctypes.c_ulonglong),
        ("sullAvailExtendedVirtual", ctypes.c_ulonglong),
    ]


def get_memory_status() -> dict:
    """avail_commit_gb is the empirically-relevant number: how much more memory the
    system can commit (RAM + pagefile) before allocations start failing. We observed
    processing succeed consistently above ~1.9GB and fail below ~1.3GB during the
    2026-07-25 reproducibility check."""
    stat = _MEMORYSTATUSEX()
    stat.dwLength = ctypes.sizeof(_MEMORYSTATUSEX)
    ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(stat))
    gb = 1024 ** 3
    return dict(
        percent_used=stat.dwMemoryLoad,
        avail_phys_gb=stat.ullAvailPhys / gb,
        avail_commit_gb=stat.ullAvailPageFile / gb,
    )
