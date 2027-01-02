"""Android Kernel + KernelSU + AnyKernel3 build plan & runner (8 GB ARM64 native-capable)."""

from __future__ import annotations

import shlex
from dataclasses import dataclass
from pathlib import Path

from ..build_profiles import assess_feasibility, compute_build_env
from ..config import ProfileId, get_workspaces_dir
from ..preflight import audit_environment


@dataclass
class KernelBuildConfig:
    codename: str
    defconfig: str
    repo_url: str = ""
    branch: str = "main"
    local_source_dir: str = ""
    arch: str = "arm64"
    use_llvm: bool = True
    compiler_mode: str = "llvm"  # llvm | llvm_gnu | gcc_lld
    enable_ksu: str = "none"  # none | kernelsu | kernelsu_next | sukisu
    package_anykernel3: bool = True
    anykernel_url: str = "https://github.com/osm0sis/AnyKernel3.git"
    shallow_clone: bool = True
    disable_thinlto: bool = True
    ccache_gb: int = 8
    profile_id: ProfileId = ProfileId.CONSERVATIVE_8GB


def build_kernel_plan(cfg: KernelBuildConfig, workspace_root: Path | None = None) -> dict[str, object]:
    """Produce preflight audit, 8 GB env flags, and exact reproducible bash script."""
    ws_root = workspace_root or get_workspaces_dir()
    codename = cfg.codename.strip() or "device"
    work_dir = ws_root / f"kernel-{codename}"
    src_dir = Path(cfg.local_source_dir).expanduser().resolve() if cfg.local_source_dir.strip() else (work_dir / "src")
    out_dir = work_dir / "out"
    dist_dir = work_dir / "dist"
    ccache_dir = work_dir / "ccache"

    audit = audit_environment(ws_root)
    snapshot = dict(audit["snapshot"])  # type: ignore[arg-type]
    profile = compute_build_env(
        profile_id=cfg.profile_id,
        snapshot=snapshot,
        target_kind="kernel",
        ccache_dir=str(ccache_dir),
        ccache_gb=cfg.ccache_gb,
        disable_thinlto=cfg.disable_thinlto,
    )
    feasibility = assess_feasibility("kernel", snapshot, audit, execution_mode="local")
    jobs = int(profile["jobs"])

    make_flags = [f"O={shlex.quote(str(out_dir))}", f"ARCH={shlex.quote(cfg.arch)}"]
    comp_mode = cfg.compiler_mode if cfg.use_llvm else "gcc_lld"
    if comp_mode == "llvm":
        make_flags.extend(["LLVM=1", "LLVM_IAS=1"])
    elif comp_mode == "llvm_gnu":
        make_flags.extend(["LLVM=1"])
    elif comp_mode == "gcc_lld":
        make_flags.extend(["LD=ld.lld"])
    make_prefix = "make " + " ".join(make_flags)

    lines = [
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f"WORK_DIR={shlex.quote(str(work_dir))}",
        f"SRC_DIR={shlex.quote(str(src_dir))}",
        f"OUT_DIR={shlex.quote(str(out_dir))}",
        f"DIST_DIR={shlex.quote(str(dist_dir))}",
        'mkdir -p "$WORK_DIR" "$OUT_DIR" "$DIST_DIR"',
        "",
        'echo "[STAGE] 1/5 Preparing kernel source..."',
    ]

    if cfg.repo_url.strip():
        depth_flag = "--depth=1" if cfg.shallow_clone else ""
        lines.extend([
            'if [ ! -d "$SRC_DIR/.git" ]; then',
            f'  git clone {depth_flag} -b {shlex.quote(cfg.branch)} {shlex.quote(cfg.repo_url.strip())} "$SRC_DIR"',
            "else",
            '  echo "Kernel source exists at $SRC_DIR"',
            "fi",
        ])
    else:
        lines.extend([
            'if [ ! -d "$SRC_DIR" ]; then',
            '  echo "ERROR: Provide repo_url or an existing local_source_dir at $SRC_DIR" >&2',
            "  exit 1",
            "fi",
        ])

    lines.append('cd "$SRC_DIR"')

    if cfg.enable_ksu in ("kernelsu", "kernelsu_next", "sukisu"):
        ksu_script = {
            "kernelsu": "https://raw.githubusercontent.com/tiann/KernelSU/main/kernel/setup.sh",
            "kernelsu_next": "https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next/next/kernel/setup.sh",
            "sukisu": "https://raw.githubusercontent.com/SukiSU-Ultra/SukiSU-Ultra/main/kernel/setup.sh",
        }[cfg.enable_ksu]
        lines.extend([
            "",
            f'echo "[STAGE] 2/5 Integrating {cfg.enable_ksu}..."',
            f'curl -LSs {shlex.quote(ksu_script)} | bash -s -',
            'if [ ! -d KernelSU ] && [ ! -d KernelSU-Next ] && [ ! -d drivers/kernelsu ]; then',
            '  echo "ERROR: KernelSU setup did not create KernelSU directory" >&2; exit 1',
            "fi",
        ])
    else:
        lines.extend(["", 'echo "[STAGE] 2/5 KernelSU skipped (stock config)..."'])

    defconfig_args = " ".join(shlex.quote(part) for part in cfg.defconfig.split() if part.strip()) or "gki_defconfig"
    lines.extend([
        "",
        f'echo "[STAGE] 3/5 Configuring defconfig ({cfg.defconfig})..."',
        f"{make_prefix} {defconfig_args}",
    ])

    if cfg.disable_thinlto:
        lines.extend([
            'if [ -x scripts/config ]; then',
            '  scripts/config --file "$OUT_DIR/.config" -d LTO_CLANG_THIN -d LTO_CLANG_FULL -e LTO_NONE || true',
            'fi',
        ])

    if cfg.enable_ksu in ("kernelsu", "kernelsu_next", "sukisu"):
        lines.extend([
            'if [ -x scripts/config ]; then',
            '  scripts/config --file "$OUT_DIR/.config" -e KSU -e KPROBES -e HAVE_KPROBES -e KPROBE_EVENTS || true',
            'fi',
        ])

    lines.extend([
        f"{make_prefix} olddefconfig",
        "",
        f'echo "[STAGE] 4/5 Compiling kernel Image with -j{jobs} (8 GB RAM survival mode)..."',
        f"{make_prefix} -j{jobs}",
        "",
        'echo "[STAGE] 5/5 Collecting artifacts..."',
        'KERNEL_IMG=""',
        'for cand in "$OUT_DIR/arch/arm64/boot/Image.gz-dtb" "$OUT_DIR/arch/arm64/boot/Image.gz" "$OUT_DIR/arch/arm64/boot/Image"; do',
        '  if [ -f "$cand" ]; then KERNEL_IMG="$cand"; break; fi',
        "done",
        'if [ -z "$KERNEL_IMG" ]; then echo "ERROR: Kernel Image not produced" >&2; exit 1; fi',
        'cp "$KERNEL_IMG" "$DIST_DIR/"',
        'echo "[ARTIFACT] $DIST_DIR/$(basename "$KERNEL_IMG")"',
        'if [ -f "$OUT_DIR/arch/arm64/boot/dtbo.img" ]; then',
        '  cp "$OUT_DIR/arch/arm64/boot/dtbo.img" "$DIST_DIR/dtbo.img"',
        '  echo "[ARTIFACT] $DIST_DIR/dtbo.img"',
        "fi",
    ])

    if cfg.package_anykernel3:
        ak_dir = work_dir / "AnyKernel3"
        zip_name = f"RomForge-Kernel-{codename}.zip"
        lines.extend([
            f'AK_DIR={shlex.quote(str(ak_dir))}',
            'if [ ! -d "$AK_DIR/.git" ]; then',
            f'  git clone --depth=1 {shlex.quote(cfg.anykernel_url)} "$AK_DIR"',
            "fi",
            'if [ -f "$AK_DIR/anykernel.sh" ]; then',
            f'  sed -i "s/^kernel.string=.*/kernel.string=RomForge Kernel ({codename})/" "$AK_DIR/anykernel.sh" || true',
            '  sed -i "s/^do.devicecheck=.*/do.devicecheck=0/" "$AK_DIR/anykernel.sh" || true',
            f'  sed -i "s/^device.name1=.*/device.name1={codename}/" "$AK_DIR/anykernel.sh" || true',
            '  sed -i "s|^BLOCK=.*|BLOCK=auto;|" "$AK_DIR/anykernel.sh" || true',
            '  sed -i "s|^IS_SLOT_DEVICE=.*|IS_SLOT_DEVICE=auto;|" "$AK_DIR/anykernel.sh" || true',
            "fi",
            'rm -f "$AK_DIR/Image" "$AK_DIR/Image.gz" "$AK_DIR/Image.gz-dtb" "$AK_DIR/dtbo.img"',
            'cp "$KERNEL_IMG" "$AK_DIR/"',
            '[ -f "$DIST_DIR/dtbo.img" ] && cp "$DIST_DIR/dtbo.img" "$AK_DIR/" || true',
            f'(cd "$AK_DIR" && zip -r9 "$DIST_DIR/{zip_name}" . -x ".git/*" "README.md" "*placeholder")',
            f'sha256sum "$DIST_DIR/{zip_name}" > "$DIST_DIR/{zip_name}.sha256"',
            f'echo "[ARTIFACT] $DIST_DIR/{zip_name}"',
        ])

    return {
        "pipeline": "kernel",
        "work_dir": str(work_dir),
        "src_dir": str(src_dir),
        "dist_dir": str(dist_dir),
        "env": profile["env"],
        "jobs": jobs,
        "notes": profile["notes"],
        "feasibility": feasibility,
        "missing_packages": audit["missing_kernel_packages"],
        "apt_command": audit["kernel_apt_command"],
        "script": "\n".join(lines) + "\n",
    }
