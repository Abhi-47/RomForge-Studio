"""Real-time Linux /proc & /sys hardware telemetry for 8 GB RAM build control."""

from __future__ import annotations

import os
import platform
import time
from pathlib import Path

BUILD_PROCESS_NAMES = frozenset({
    "clang",
    "clang++",
    "clang-18",
    "clang-19",
    "ld.lld",
    "lld",
    "ld",
    "cc1",
    "cc1plus",
    "gcc",
    "g++",
    "aarch64-linux-g",
    "java",
    "javac",
    "metalava",
    "d8",
    "r8",
    "soong_build",
    "soong_ui",
    "ninja",
    "kati",
    "ckati",
    "rustc",
    "cargo",
    "make",
    "box64",
    "qemu-x86_64",
    "qemu-x86_64-sta",
    "repo",
    "git",
})


def parse_meminfo_text(text: str) -> dict[str, int]:
    """Parse /proc/meminfo text into MB values."""
    raw_kb: dict[str, int] = {}
    for line in text.splitlines():
        if ":" not in line:
            continue
        key, rest = line.split(":", 1)
        parts = rest.strip().split()
        if not parts:
            continue
        try:
            raw_kb[key.strip()] = int(parts[0])
        except ValueError:
            continue

    def mb(name: str) -> int:
        return raw_kb.get(name, 0) // 1024

    total = mb("MemTotal")
    avail = mb("MemAvailable") or (mb("MemFree") + mb("Buffers") + mb("Cached"))
    swap_total = mb("SwapTotal")
    swap_free = mb("SwapFree")
    return {
        "mem_total_mb": total,
        "mem_available_mb": avail,
        "mem_free_mb": mb("MemFree"),
        "mem_used_mb": max(0, total - avail),
        "cached_mb": mb("Cached"),
        "buffers_mb": mb("Buffers"),
        "swap_total_mb": swap_total,
        "swap_free_mb": swap_free,
        "swap_used_mb": max(0, swap_total - swap_free),
        "dirty_mb": mb("Dirty"),
        "writeback_mb": mb("Writeback"),
    }


def collect_memory_info() -> dict[str, int]:
    try:
        return parse_meminfo_text(Path("/proc/meminfo").read_text(encoding="utf-8"))
    except OSError:
        return {
            "mem_total_mb": 0,
            "mem_available_mb": 0,
            "mem_free_mb": 0,
            "mem_used_mb": 0,
            "cached_mb": 0,
            "buffers_mb": 0,
            "swap_total_mb": 0,
            "swap_free_mb": 0,
            "swap_used_mb": 0,
            "dirty_mb": 0,
            "writeback_mb": 0,
        }


def parse_swaps_text(text: str) -> list[dict[str, object]]:
    """Parse /proc/swaps entries."""
    entries: list[dict[str, object]] = []
    for line in text.splitlines()[1:]:
        parts = line.split()
        if len(parts) < 5:
            continue
        try:
            size_kb = int(parts[2])
            used_kb = int(parts[3])
            priority = int(parts[4])
        except ValueError:
            continue
        entries.append({
            "filename": parts[0],
            "type": parts[1],
            "size_mb": size_kb // 1024,
            "used_mb": used_kb // 1024,
            "priority": priority,
        })
    return entries


def collect_swaps() -> list[dict[str, object]]:
    try:
        return parse_swaps_text(Path("/proc/swaps").read_text(encoding="utf-8"))
    except OSError:
        return []


def parse_psi_file(text: str) -> dict[str, float]:
    """Parse Linux PSI file (some/full avg10/avg60)."""
    out: dict[str, float] = {}
    for line in text.splitlines():
        parts = line.split()
        if not parts:
            continue
        kind = parts[0]
        if kind not in ("some", "full"):
            continue
        for token in parts[1:]:
            if "=" not in token:
                continue
            k, v = token.split("=", 1)
            if k in ("avg10", "avg60"):
                try:
                    out[f"{kind}_{k}"] = float(v)
                except ValueError:
                    pass
    return out


def collect_psi() -> dict[str, dict[str, float]]:
    result: dict[str, dict[str, float]] = {"memory": {}, "cpu": {}, "io": {}}
    for metric in ("memory", "cpu", "io"):
        path = Path(f"/proc/pressure/{metric}")
        try:
            if path.exists():
                result[metric] = parse_psi_file(path.read_text(encoding="utf-8"))
        except OSError:
            pass
    return result


def collect_thermals() -> dict[str, object]:
    """Read plausible SoC/CPU/battery thermal zones from sysfs."""
    zones: list[dict[str, object]] = []
    thermal_root = Path("/sys/class/thermal")
    if thermal_root.exists():
        for zone_dir in sorted(thermal_root.glob("thermal_zone*")):
            try:
                raw_temp = (zone_dir / "temp").read_text(encoding="utf-8").strip()
                val = int(raw_temp)
                temp_c = val / 1000.0 if abs(val) > 200 else float(val)
                if not (-10.0 <= temp_c <= 130.0):
                    continue
                ztype = "unknown"
                type_file = zone_dir / "type"
                if type_file.exists():
                    ztype = type_file.read_text(encoding="utf-8").strip()
                zones.append({"zone": zone_dir.name, "type": ztype, "temp_c": round(temp_c, 1)})
            except (OSError, ValueError):
                continue

    max_temp = max((float(z["temp_c"]) for z in zones), default=0.0)
    cpu_zones = [
        float(z["temp_c"])
        for z in zones
        if any(k in str(z["type"]).lower() for k in ("cpu", "soc", "ap", "tsens", "cluster", "big", "little"))
    ]
    soc_temp = max(cpu_zones) if cpu_zones else max_temp
    return {
        "max_temp_c": round(max_temp, 1),
        "soc_temp_c": round(soc_temp, 1),
        "zone_count": len(zones),
        "zones": zones[:12],
    }


def collect_disk(path: str | Path) -> dict[str, object]:
    target = Path(path)
    while not target.exists() and target != target.parent:
        target = target.parent
    try:
        st = os.statvfs(target)
        total = st.f_blocks * st.f_frsize
        free = st.f_bavail * st.f_frsize
        used = max(0, total - free)
        gb = 1024 ** 3
        pct = round((used / total) * 100.0, 1) if total > 0 else 0.0
        return {
            "path": str(target),
            "total_gb": round(total / gb, 2),
            "free_gb": round(free / gb, 2),
            "used_gb": round(used / gb, 2),
            "used_pct": pct,
        }
    except OSError:
        return {"path": str(target), "total_gb": 0.0, "free_gb": 0.0, "used_gb": 0.0, "used_pct": 0.0}


def collect_top_build_processes(limit: int = 8) -> list[dict[str, object]]:
    """Inspect active compiler/linker/build processes in /proc without spawning ps."""
    page_size = os.sysconf("SC_PAGE_SIZE")
    procs: list[dict[str, object]] = []
    proc_root = Path("/proc")
    if not proc_root.exists():
        return procs

    for entry in proc_root.iterdir():
        if not entry.name.isdigit():
            continue
        try:
            comm = (entry / "comm").read_text(encoding="utf-8", errors="replace").strip()
            statm_parts = (entry / "statm").read_text(encoding="utf-8").split()
            if len(statm_parts) < 2:
                continue
            rss_mb = (int(statm_parts[1]) * page_size) // (1024 * 1024)
            is_build = comm in BUILD_PROCESS_NAMES or any(
                key in comm.lower() for key in ("clang", "lld", "gcc", "soong", "ninja", "java", "qemu", "box64")
            )
            if not is_build and rss_mb < 150:
                continue
            cmdline = (entry / "cmdline").read_bytes().replace(b"\x00", b" ").decode("utf-8", errors="replace").strip()
            procs.append({
                "pid": int(entry.name),
                "name": comm,
                "rss_mb": rss_mb,
                "is_build_tool": is_build,
                "cmd": cmdline[:140] if cmdline else comm,
            })
        except (OSError, ValueError):
            continue

    procs.sort(key=lambda item: (bool(item["is_build_tool"]), int(item["rss_mb"])), reverse=True)
    return procs[:limit]


def collect_snapshot(workspace_dir: str | Path) -> dict[str, object]:
    """Collect full system snapshot used by dashboard, profiler, and RamWatchdog."""
    try:
        load1, load5, load15 = os.getloadavg()
    except OSError:
        load1 = load5 = load15 = 0.0

    mem = collect_memory_info()
    swaps = collect_swaps()
    psi = collect_psi()
    thermals = collect_thermals()
    disk = collect_disk(workspace_dir)

    return {
        "timestamp": int(time.time()),
        "arch": platform.machine(),
        "kernel_release": platform.release(),
        "cpu_cores": os.cpu_count() or 1,
        "load_avg": [round(load1, 2), round(load5, 2), round(load15, 2)],
        "memory": mem,
        "swaps": swaps,
        "psi": psi,
        "thermals": thermals,
        "disk": disk,
        "top_processes": collect_top_build_processes(),
    }
