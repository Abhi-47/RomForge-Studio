"""Recovery (TWRP / OrangeFox) validator & hybrid builder (preflight + 8 GB local or CI)."""

from __future__ import annotations

import shlex
from dataclasses import dataclass
from pathlib import Path

from ..build_profiles import assess_feasibility, compute_build_env
from ..config import ProfileId, get_workspaces_dir
from ..device_probe import inspect_local_tree
from ..preflight import audit_environment


@dataclass
class RecoveryBuildConfig:
    device_tree_path: str
    codename: str = ""
    brand: str = "motorola"
    flavor: str = "twrp-14.1"
    manifest_url: str = "https://github.com/minimal-manifest-twrp/platform_manifest_twrp_aosp.git"
    mode: str = "preflight_only"  # preflight_only | local_8gb | github_actions
    shallow_sync: bool = True
    profile_id: ProfileId = ProfileId.CONSERVATIVE_8GB


def build_recovery_plan(cfg: RecoveryBuildConfig, workspace_root: Path | None = None) -> dict[str, object]:
    ws_root = workspace_root or get_workspaces_dir()
    tree_path = Path(cfg.device_tree_path).expanduser().resolve()
    tree_info = inspect_local_tree(tree_path)

    product = dict(tree_info.get("product", {}))  # type: ignore[arg-type]
    codename = cfg.codename.strip() or str(product.get("PRODUCT_DEVICE", "")).strip() or "device"
    brand = cfg.brand.strip() or str(product.get("PRODUCT_BRAND", "")).strip() or "generic"
    lunch_product = str(product.get("PRODUCT_NAME", f"twrp_{codename}")).strip() or f"twrp_{codename}"

    work_dir = ws_root / f"recovery-{codename}"
    audit = audit_environment(ws_root)
    snapshot = dict(audit["snapshot"])  # type: ignore[arg-type]
    profile = compute_build_env(profile_id=cfg.profile_id, snapshot=snapshot, target_kind="recovery")
    feasibility = assess_feasibility(
        "recovery",
        snapshot,
        audit,
        execution_mode="cloud_github" if cfg.mode == "github_actions" else "local",
    )

    jobs = int(profile["jobs"])
    lines = [
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f"TREE_DIR={shlex.quote(str(tree_path))}",
        f"WORK_DIR={shlex.quote(str(work_dir))}",
        'echo "[STAGE] 1/3 Inspecting recovery device tree at $TREE_DIR..."',
        'if [ ! -d "$TREE_DIR" ]; then echo "ERROR: Device tree not found: $TREE_DIR" >&2; exit 1; fi',
        'if [ -f "$TREE_DIR/scripts/test_tree.py" ]; then',
        '  echo "[STAGE] Running device tree preflight test_tree.py..."',
        '  (cd "$TREE_DIR" && python3 scripts/test_tree.py)',
        "else",
        '  test -f "$TREE_DIR/BoardConfig.mk" && echo "Verified BoardConfig.mk exists"',
        '  test -f "$TREE_DIR/AndroidProducts.mk" && echo "Verified AndroidProducts.mk exists"',
        "fi",
    ]

    if cfg.mode == "local_8gb":
        depth = "--depth=1" if cfg.shallow_sync else ""
        lines.extend([
            'mkdir -p "$WORK_DIR"',
            'cd "$WORK_DIR"',
            'echo "[STAGE] 2/3 Syncing minimal recovery manifest..."',
            'if [ ! -d .repo ]; then',
            f'  repo init {depth} -u {shlex.quote(cfg.manifest_url)} -b {shlex.quote(cfg.flavor)} --no-clone-bundle',
            "fi",
            f'repo sync -c --no-tags --no-clone-bundle -j{min(4, max(1, jobs))}',
            f'mkdir -p device/{shlex.quote(brand)}',
            f'ln -sfn "$TREE_DIR" device/{shlex.quote(brand)}/{shlex.quote(codename)}',
            'echo "[STAGE] 3/3 Building recoveryimage (8 GB RAM capped)..."',
            "set +euo pipefail",
            "source build/envsetup.sh",
            f"lunch {shlex.quote(lunch_product)}-eng",
            "set -e",
            f"mka -j{jobs} recoveryimage",
            f'if [ -f "out/target/product/{codename}/recovery.img" ]; then',
            f'  echo "[ARTIFACT] $WORK_DIR/out/target/product/{codename}/recovery.img"',
            "fi",
        ])
    else:
        lines.extend([
            'echo "[STAGE] 2/3 Preflight complete. Use Cloud Offload tab to trigger .github/workflows/build-twrp.yml or switch to local_8gb."',
        ])

    return {
        "pipeline": "recovery",
        "codename": codename,
        "lunch_product": lunch_product,
        "tree_info": tree_info,
        "work_dir": str(work_dir),
        "env": profile["env"],
        "jobs": jobs,
        "notes": profile["notes"],
        "feasibility": feasibility,
        "missing_packages": audit["missing_rom_packages"],
        "apt_command": audit["rom_apt_command"],
        "script": "\n".join(lines) + "\n",
    }
