"""Toolchain, architecture, header, and binary preflight auditor."""

from __future__ import annotations

import platform
import shutil
from pathlib import Path

from .telemetry import collect_snapshot

TOOL_APT_MAP: dict[str, str] = {
    "git": "git",
    "curl": "curl",
    "python3": "python3",
    "zip": "zip",
    "unzip": "unzip",
    "rsync": "rsync",
    "clang": "clang",
    "ld.lld": "lld",
    "llvm-ar": "llvm",
    "gcc": "build-essential",
    "g++": "build-essential",
    "make": "make",
    "bison": "bison",
    "flex": "flex",
    "bc": "bc",
    "cpio": "cpio",
    "lz4": "lz4",
    "dtc": "device-tree-compiler",
    "ccache": "ccache",
    "ninja": "ninja-build",
    "java": "openjdk-17-jdk",
    "javac": "openjdk-17-jdk",
    "xmllint": "libxml2-utils",
    "mksquashfs": "squashfs-tools",
    "adb": "adb",
    "fastboot": "fastboot",
    "qemu-x86_64": "qemu-user",
    "ssh": "openssh-client",
}

HEADER_APT_MAP: dict[str, str] = {
    "/usr/include/openssl/ssl.h": "libssl-dev",
    "/usr/include/libelf.h": "libelf-dev",
    "/usr/include/zlib.h": "zlib1g-dev",
    "/usr/include/ncurses.h": "libncurses-dev",
}


def audit_environment(workspace_dir: str | Path) -> dict[str, object]:
    """Audit binaries, C/kernel headers, emulator availability, and missing apt packages."""
    snapshot = collect_snapshot(workspace_dir)
    arch = platform.machine()

    tools: dict[str, str | None] = {}
    for binary in (
        "git", "repo", "curl", "python3", "zip", "unzip", "rsync",
        "clang", "ld.lld", "llvm-ar", "llvm-objcopy", "gcc", "g++", "make",
        "bison", "flex", "bc", "cpio", "lz4", "dtc", "ccache",
        "ninja", "java", "javac", "xmllint", "mksquashfs",
        "adb", "fastboot", "box64", "qemu-x86_64", "qemu-x86_64-static", "ssh",
    ):
        tools[binary] = shutil.which(binary)

    headers: dict[str, bool] = {}
    for hdr in HEADER_APT_MAP:
        headers[hdr] = Path(hdr).exists()

    missing_kernel_pkgs: list[str] = []
    for binary in ("git", "curl", "zip", "clang", "ld.lld", "llvm-ar", "gcc", "make", "bison", "flex", "bc", "cpio", "lz4", "dtc", "ccache"):
        if not tools.get(binary):
            pkg = TOOL_APT_MAP.get(binary)
            if pkg and pkg not in missing_kernel_pkgs:
                missing_kernel_pkgs.append(pkg)
    for hdr, pkg in HEADER_APT_MAP.items():
        if not headers.get(hdr) and pkg not in missing_kernel_pkgs:
            missing_kernel_pkgs.append(pkg)

    missing_rom_pkgs = list(missing_kernel_pkgs)
    for binary in ("rsync", "ninja", "java", "xmllint", "mksquashfs", "unzip"):
        if not tools.get(binary):
            pkg = TOOL_APT_MAP.get(binary)
            if pkg and pkg not in missing_rom_pkgs:
                missing_rom_pkgs.append(pkg)
    if arch in ("aarch64", "arm64") and not (tools.get("box64") or tools.get("qemu-x86_64") or tools.get("qemu-x86_64-static")):
        missing_rom_pkgs.append("qemu-user")

    kernel_apt_cmd = (
        f"sudo apt-get update && sudo apt-get install -y --no-install-recommends {' '.join(missing_kernel_pkgs)}"
        if missing_kernel_pkgs else ""
    )
    rom_apt_cmd = (
        f"sudo apt-get update && sudo apt-get install -y --no-install-recommends {' '.join(missing_rom_pkgs)}"
        if missing_rom_pkgs else ""
    )

    return {
        "arch": arch,
        "tools": {k: (v is not None) for k, v in tools.items()},
        "tool_paths": {k: v for k, v in tools.items() if v is not None},
        "headers": headers,
        "missing_kernel_packages": missing_kernel_pkgs,
        "missing_rom_packages": missing_rom_pkgs,
        "kernel_apt_command": kernel_apt_cmd,
        "rom_apt_command": rom_apt_cmd,
        "repo_tool_install_hint": (
            "" if tools.get("repo") else
            "mkdir -p ~/.local/bin && curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o ~/.local/bin/repo && chmod +x ~/.local/bin/repo"
        ),
        "snapshot": snapshot,
    }
