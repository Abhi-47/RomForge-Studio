"""Full Custom ROM (LineageOS / crDroid / AOSP) builder — Cloud Offload + Extreme 8 GB Local Engine."""

from __future__ import annotations

import shlex
from dataclasses import dataclass
from pathlib import Path

from ..build_profiles import assess_feasibility, compute_build_env
from ..config import ProfileId, get_workspaces_dir
from ..preflight import audit_environment

ROM_PRESETS: dict[str, dict[str, str]] = {
    "lineage-22.1": {
        "label": "LineageOS 22.1 (Android 15)",
        "manifest_url": "https://github.com/LineageOS/android.git",
        "branch": "lineage-22.1",
        "lunch_prefix": "lineage",
        "target": "bacon",
    },
    "lineage-21.0": {
        "label": "LineageOS 21.0 (Android 14)",
        "manifest_url": "https://github.com/LineageOS/android.git",
        "branch": "lineage-21.0",
        "lunch_prefix": "lineage",
        "target": "bacon",
    },
    "crdroid-11.0": {
        "label": "crDroid 11.x (Android 15)",
        "manifest_url": "https://github.com/crdroidandroid/android.git",
        "branch": "15.0",
        "lunch_prefix": "lineage",
        "target": "bacon",
    },
    "aosp-15": {
        "label": "Pure AOSP (Android 15)",
        "manifest_url": "https://android.googlesource.com/platform/manifest",
        "branch": "android-15.0.0_r5",
        "lunch_prefix": "aosp",
        "target": "otapackage",
    },
}


@dataclass
class RomBuildConfig:
    codename: str
    rom_flavor: str = "lineage-22.1"
    manifest_url: str = ""
    branch: str = ""
    lunch_prefix: str = ""
    build_variant: str = "userdebug"
    target: str = "bacon"
    roomservice_xml: str = ""
    execution_mode: str = "cloud_github"  # cloud_github | remote_ssh | local_8gb_extreme
    shallow_sync: bool = True
    prune_repo_after_sync: bool = True
    staged_compile: bool = True
    disable_thinlto: bool = True
    ccache_gb: int = 20
    profile_id: ProfileId = ProfileId.EXTREME_AOSP_8GB


def build_rom_plan(cfg: RomBuildConfig, workspace_root: Path | None = None) -> dict[str, object]:
    ws_root = workspace_root or get_workspaces_dir()
    preset = ROM_PRESETS.get(cfg.rom_flavor, ROM_PRESETS["lineage-22.1"])
    codename = cfg.codename.strip() or "eqe"
    manifest_url = cfg.manifest_url.strip() or preset["manifest_url"]
    branch = cfg.branch.strip() or preset["branch"]
    lunch_prefix = cfg.lunch_prefix.strip() or preset["lunch_prefix"]
    target = cfg.target.strip() or preset["target"]
    lunch_combo = f"{lunch_prefix}_{codename}-{cfg.build_variant}"

    work_dir = ws_root / f"rom-{cfg.rom_flavor}-{codename}"
    ccache_dir = ws_root / "ccache-rom"

    audit = audit_environment(ws_root)
    snapshot = dict(audit["snapshot"])  # type: ignore[arg-type]
    profile = compute_build_env(
        profile_id=cfg.profile_id,
        snapshot=snapshot,
        target_kind="rom",
        ccache_dir=str(ccache_dir),
        ccache_gb=cfg.ccache_gb,
        disable_thinlto=cfg.disable_thinlto,
    )
    feasibility = assess_feasibility("rom", snapshot, audit, execution_mode=cfg.execution_mode)
    jobs = int(profile["jobs"])

    sync_jobs = 2 if cfg.execution_mode == "local_8gb_extreme" else 8
    depth_flag = "--depth=1" if cfg.shallow_sync else ""

    lines = [
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f"WORK_DIR={shlex.quote(str(work_dir))}",
        'mkdir -p "$WORK_DIR" "$WORK_DIR/.repo/local_manifests"',
        'cd "$WORK_DIR"',
        "",
        f'echo "[STAGE] 1/5 Initializing {cfg.rom_flavor} manifest ({branch})..."',
        'if [ ! -f .repo/manifest.xml ]; then',
        f'  repo init {depth_flag} -u {shlex.quote(manifest_url)} -b {shlex.quote(branch)} --git-lfs --no-clone-bundle',
        "fi",
    ]

    if cfg.roomservice_xml.strip():
        lines.extend([
            "cat > .repo/local_manifests/roomservice.xml << 'ROMFORGE_EOF'",
            cfg.roomservice_xml.strip(),
            "ROMFORGE_EOF",
        ])

    lines.extend([
        "",
        f'echo "[STAGE] 2/5 Syncing source tree (-j{sync_jobs}, shallow={cfg.shallow_sync})..."',
        f"repo sync -c --force-sync --no-tags --no-clone-bundle --optimized-fetch -j{sync_jobs}",
    ])

    if cfg.prune_repo_after_sync:
        lines.append('echo "[STAGE] Pruning .repo objects to reclaim disk space..."; rm -rf .repo/project-objects')

    lines.extend([
        "",
        f'echo "[STAGE] 3/5 Configuring lunch ({lunch_combo})..."',
        "set +euo pipefail",
        "source build/envsetup.sh",
        f"lunch {shlex.quote(lunch_combo)} || lunch {shlex.quote(lunch_prefix + '_' + codename)}-ap2a-{shlex.quote(cfg.build_variant)}",
        "set -e",
    ])

    if cfg.staged_compile:
        lines.extend([
            "",
            f'echo "[STAGE] 4/5 Staged pre-build (bootimage + vendorbootimage) at -j{jobs}..."',
            f"m -j{jobs} bootimage || true",
            f"m -j{jobs} vendorbootimage || true",
        ])

    lines.extend([
        "",
        f'echo "[STAGE] 5/5 Building final ROM target ({target}) at -j{jobs}..."',
        f"m -j{jobs} {shlex.quote(target)}",
        f'OUT_PRODUCT="out/target/product/{codename}"',
        'for z in "$OUT_PRODUCT"/*.zip "$OUT_PRODUCT"/boot.img "$OUT_PRODUCT"/vendor_boot.img; do',
        '  if [ -f "$z" ]; then echo "[ARTIFACT] $WORK_DIR/$z"; fi',
        "done",
    ])

    return {
        "pipeline": "rom",
        "rom_flavor": cfg.rom_flavor,
        "codename": codename,
        "lunch_combo": lunch_combo,
        "execution_mode": cfg.execution_mode,
        "work_dir": str(work_dir),
        "env": profile["env"],
        "jobs": jobs,
        "notes": profile["notes"],
        "feasibility": feasibility,
        "missing_packages": audit["missing_rom_packages"],
        "apt_command": audit["rom_apt_command"],
        "presets": ROM_PRESETS,
        "script": "\n".join(lines) + "\n",
    }
