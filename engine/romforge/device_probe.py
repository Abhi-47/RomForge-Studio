"""Inspect connected ADB devices and existing Android/TWRP device trees."""

from __future__ import annotations

import re
import shutil
import subprocess
from pathlib import Path

BOARD_KEYS = (
    "TARGET_ARCH",
    "TARGET_ARCH_VARIANT",
    "TARGET_CPU_ABI",
    "TARGET_2ND_ARCH",
    "TARGET_BOARD_PLATFORM",
    "TARGET_BOOTLOADER_BOARD_NAME",
    "BOARD_KERNEL_PAGESIZE",
    "BOARD_KERNEL_BASE",
    "BOARD_KERNEL_CMDLINE",
    "BOARD_BOOTIMG_HEADER_VERSION",
    "BOARD_MKBOOTIMG_ARGS",
    "AB_OTA_UPDATER",
    "BOARD_USES_RECOVERY_AS_BOOT",
    "BOARD_USES_METADATA_PARTITION",
    "BOARD_SUPER_PARTITION_SIZE",
    "TW_DEVICE_VERSION",
    "TW_THEME",
)

KEY_ASSIGN_RE = re.compile(r"^\s*([A-Z0-9_]+)\s*[:+?]?=\s*(.+?)\s*$")


def parse_makefile_vars(text: str) -> dict[str, str]:
    """Extract simple KEY := VALUE assignments across multi-line backslash continuations."""
    merged_lines: list[str] = []
    buf = ""
    for raw in text.splitlines():
        stripped = raw.rstrip()
        if stripped.startswith("#"):
            continue
        if stripped.endswith("\\"):
            buf += stripped[:-1].strip() + " "
        else:
            buf += stripped
            merged_lines.append(buf)
            buf = ""
    if buf:
        merged_lines.append(buf)

    parsed: dict[str, str] = {}
    for line in merged_lines:
        match = KEY_ASSIGN_RE.match(line)
        if match:
            parsed[match.group(1)] = match.group(2).strip()
    return parsed


def inspect_local_tree(tree_path: str | Path) -> dict[str, object]:
    """Inspect a device tree directory (LineageOS/AOSP/TWRP) and return structured metadata."""
    root = Path(tree_path).expanduser().resolve()
    if not root.exists() or not root.is_dir():
        return {"exists": False, "path": str(root), "error": "Directory does not exist"}

    board_vars: dict[str, str] = {}
    board_mk = root / "BoardConfig.mk"
    if board_mk.exists():
        all_vars = parse_makefile_vars(board_mk.read_text(encoding="utf-8", errors="replace"))
        for key in BOARD_KEYS:
            if key in all_vars:
                board_vars[key] = all_vars[key]

    device_vars: dict[str, str] = {}
    for candidate in sorted(root.glob("*.mk")):
        if candidate.name == "BoardConfig.mk":
            continue
        parsed = parse_makefile_vars(candidate.read_text(encoding="utf-8", errors="replace"))
        for k in (
            "PRODUCT_NAME",
            "PRODUCT_DEVICE",
            "PRODUCT_BRAND",
            "PRODUCT_MODEL",
            "PRODUCT_MANUFACTURER",
            "PRODUCT_SHIPPING_API_LEVEL",
            "AB_OTA_PARTITIONS",
        ):
            if k in parsed:
                device_vars[k] = parsed[k]

    has_test_script = (root / "scripts" / "test_tree.py").exists()
    workflows = [p.name for p in sorted((root / ".github" / "workflows").glob("*.yml"))] if (root / ".github" / "workflows").exists() else []

    return {
        "exists": True,
        "path": str(root),
        "name": root.name,
        "files": {
            "BoardConfig.mk": board_mk.exists(),
            "device.mk": (root / "device.mk").exists(),
            "AndroidProducts.mk": (root / "AndroidProducts.mk").exists(),
            "Android.mk": (root / "Android.mk").exists(),
            "test_tree.py": has_test_script,
        },
        "workflows": workflows,
        "board": board_vars,
        "product": device_vars,
    }


def discover_device_trees(search_roots: list[Path] | None = None) -> list[dict[str, object]]:
    """Find Android/TWRP device tree directories in known workspace locations."""
    repo_parent = Path(__file__).resolve().parents[3]
    roots = search_roots or [
        repo_parent,
        Path.home() / "logs",
        Path.home() / "romforge-workspaces",
    ]
    found: list[dict[str, object]] = []
    seen: set[str] = set()
    for base in roots:
        try:
            if not base.exists() or not base.is_dir():
                continue
            children = sorted(base.iterdir())
        except OSError:
            continue
        for child in children:
            try:
                if not child.is_dir():
                    continue
                resolved = str(child.resolve())
                if resolved in seen:
                    continue
                if (child / "BoardConfig.mk").exists() or (child / "AndroidProducts.mk").exists():
                    seen.add(resolved)
                    found.append(inspect_local_tree(child))
                elif (child / "device").is_dir():
                    for board in child.glob("device/*/*/BoardConfig.mk"):
                        tree_dir = str(board.parent.resolve())
                        if tree_dir not in seen:
                            seen.add(tree_dir)
                            found.append(inspect_local_tree(board.parent))
            except OSError:
                continue
    return found


def probe_adb_devices() -> dict[str, object]:
    """List connected ADB devices if adb is installed and server responds."""
    adb_bin = shutil.which("adb")
    if not adb_bin:
        return {"available": False, "devices": [], "error": "adb binary not found"}
    try:
        proc = subprocess.run(
            [adb_bin, "devices", "-l"],
            capture_output=True,
            text=True,
            timeout=5,
        )
        devices: list[dict[str, str]] = []
        for line in proc.stdout.splitlines()[1:]:
            line = line.strip()
            if not line:
                continue
            parts = line.split()
            serial = parts[0]
            state = parts[1] if len(parts) > 1 else "unknown"
            meta = {"serial": serial, "state": state}
            for token in parts[2:]:
                if ":" in token:
                    k, v = token.split(":", 1)
                    meta[k] = v
            devices.append(meta)
        return {"available": True, "devices": devices, "error": proc.stderr.strip() if proc.returncode != 0 else ""}
    except (subprocess.SubprocessError, OSError) as exc:
        return {"available": True, "devices": [], "error": str(exc)}


def probe_device_props_adb(serial: str | None = None) -> dict[str, object]:
    """Read key build/hardware properties from a connected ADB device."""
    adb_bin = shutil.which("adb")
    if not adb_bin:
        return {"ok": False, "props": {}, "error": "adb not found"}
    cmd = [adb_bin]
    if serial:
        cmd.extend(["-s", serial])
    cmd.extend(["shell", "getprop"])
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=6)
        if proc.returncode != 0:
            return {"ok": False, "props": {}, "error": proc.stderr.strip() or "adb getprop failed"}
        wanted = {
            "ro.product.device",
            "ro.product.brand",
            "ro.product.model",
            "ro.product.manufacturer",
            "ro.board.platform",
            "ro.boot.hardware",
            "ro.build.version.release",
            "ro.build.version.sdk",
            "ro.product.cpu.abilist",
            "ro.boot.slot_suffix",
            "ro.virtual_ab.enabled",
            "ro.boot.dynamic_partitions",
            "ro.product.first_api_level",
        }
        props: dict[str, str] = {}
        prop_re = re.compile(r"^\[([^\]]+)\]: \[(.*)\]$")
        for line in proc.stdout.splitlines():
            m = prop_re.match(line.strip())
            if m and m.group(1) in wanted:
                props[m.group(1)] = m.group(2)
        return {"ok": True, "props": props, "error": ""}
    except (subprocess.SubprocessError, OSError) as exc:
        return {"ok": False, "props": {}, "error": str(exc)}
