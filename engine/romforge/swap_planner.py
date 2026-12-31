"""Swapfile + zRAM planner and non-destructive script generator (never auto-runs sudo)."""

from __future__ import annotations

import shlex


def analyze_swap_need(target_kind: str, snapshot: dict[str, object]) -> dict[str, object]:
    mem = dict(snapshot.get("memory", {}))  # type: ignore[arg-type]
    disk = dict(snapshot.get("disk", {}))  # type: ignore[arg-type]

    mem_total_mb = int(mem.get("mem_total_mb", 7168))
    swap_total_mb = int(mem.get("swap_total_mb", 0))
    free_gb = float(disk.get("free_gb", 0.0))

    target_swap_gb = {
        "kernel": 8,
        "recovery": 16,
        "rom": 24,
    }.get(target_kind, 16)

    if mem_total_mb >= 15000:
        target_swap_gb = max(4, target_swap_gb // 2)

    max_safe_disk_gb = max(0, int(free_gb * 0.35))
    recommended_gb = min(target_swap_gb, max_safe_disk_gb) if max_safe_disk_gb > 0 else 0
    deficit_gb = max(0, recommended_gb - (swap_total_mb // 1024))

    return {
        "target_kind": target_kind,
        "current_ram_mb": mem_total_mb,
        "current_swap_mb": swap_total_mb,
        "free_disk_gb": free_gb,
        "recommended_total_swap_gb": recommended_gb,
        "additional_swap_gb": deficit_gb,
        "needs_swap": deficit_gb > 0,
        "notes": [
            "Swapfile absorbs ld.lld/Soong/JVM memory spikes on 8 GB devices instead of triggering Linux OOM killer.",
            "vm.swappiness=100 + vm.vfs_cache_pressure=50 keeps active build caches responsive while paging cold pages.",
            "Scripts are generated for your review; RomForge never invokes sudo silently.",
        ],
    }


def generate_swap_script(
    swap_path: str = "/swapfile.romforge",
    size_gb: int = 16,
    swappiness: int = 100,
) -> dict[str, str]:
    """Generate idempotent setup & teardown scripts for a Linux swapfile."""
    size_gb = max(1, min(64, int(size_gb)))
    swappiness = max(10, min(200, int(swappiness)))
    quoted_path = shlex.quote(swap_path)
    mb = size_gb * 1024

    setup_script = "\n".join([
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f"SWAP_FILE={quoted_path}",
        f"SIZE_MB={mb}",
        'if swapon --show=NAME --noheadings 2>/dev/null | grep -Fxq "$SWAP_FILE" || grep -Fq "$SWAP_FILE" /proc/swaps; then',
        '  echo "Swap already active: $SWAP_FILE"',
        "else",
        '  if [ ! -f "$SWAP_FILE" ]; then',
        '    echo "Creating ${SIZE_MB}M swapfile at $SWAP_FILE..."',
        '    sudo fallocate -l "${SIZE_MB}M" "$SWAP_FILE" || sudo dd if=/dev/zero of="$SWAP_FILE" bs=1M count="$SIZE_MB" status=progress',
        '    sudo chmod 600 "$SWAP_FILE"',
        '    sudo mkswap "$SWAP_FILE"',
        "  fi",
        '  if ! sudo swapon -p 10 "$SWAP_FILE" 2>/dev/null; then',
        '    echo "Retrying swapfile with non-sparse zero-filled blocks (dd)..."',
        '    sudo rm -f "$SWAP_FILE"',
        '    sudo dd if=/dev/zero of="$SWAP_FILE" bs=1M count="$SIZE_MB" status=progress',
        '    sudo chmod 600 "$SWAP_FILE"',
        '    sudo mkswap "$SWAP_FILE"',
        '    sudo swapon -p 10 "$SWAP_FILE"',
        "  fi",
        "fi",
        f"sudo sysctl -w vm.swappiness={swappiness} >/dev/null || true",
        "sudo sysctl -w vm.vfs_cache_pressure=50 >/dev/null || true",
        "sudo sysctl -w vm.page-cluster=0 >/dev/null || true",
        "free -h",
        "cat /proc/swaps",
    ])

    teardown_script = "\n".join([
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f"SWAP_FILE={quoted_path}",
        'if swapon --show=NAME --noheadings | grep -Fxq "$SWAP_FILE"; then',
        '  sudo swapoff "$SWAP_FILE"',
        "fi",
        'if [ -f "$SWAP_FILE" ]; then',
        '  sudo rm -f "$SWAP_FILE"',
        "fi",
        "free -h",
    ])

    return {
        "swap_path": swap_path,
        "size_gb": str(size_gb),
        "setup_script": setup_script + "\n",
        "teardown_script": teardown_script + "\n",
    }
