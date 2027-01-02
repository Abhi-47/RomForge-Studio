"""Curated selectable catalogs for devices, ROMs, kernels, recoveries, and build options."""

from __future__ import annotations

from pathlib import Path

DEVICE_PRESETS: list[dict[str, object]] = [
    {
        "id": "motorola_eqe",
        "label": "Motorola Edge 50 Pro (eqe)",
        "codename": "eqe",
        "brand": "motorola",
        "manufacturer": "motorola",
        "model": "Motorola Edge 50 Pro",
        "platform": "crow",
        "ab_partitions": True,
        "virtual_ab": True,
        "dynamic_partitions": True,
        "boot_header_version": 4,
        "page_size": 4096,
        "shipping_api_level": 34,
        "default_defconfig": "gki_defconfig vendor/kalama_GKI.config vendor/ext_config/moto-kalama.config vendor/ext_config/moto-kalama-gki.config vendor/ext_config/moto-kalama-eqe.config",
        "kernel_repo": "https://github.com/Abhi-47/android_kernel_motorola_sm7550.git",
        "kernel_branch": "kernel-lts-210-correct",
        "device_repo": "Abhi-47/android_device_motorola_eqe",
        "device_branch": "sixteen",
        "vendor_repo": "Abhi-47/proprietary_vendor_motorola_eqe",
        "vendor_branch": "sixteen",
        "twrp_repo": "Abhi-47/twrp_device_motorola_eqe",
        "twrp_branch": "main",
    },
    {
        "id": "qualcomm_gki",
        "label": "Qualcomm Modern GKI (arm64 A/B)",
        "codename": "qcom_gki",
        "brand": "qualcomm",
        "manufacturer": "qualcomm",
        "model": "Qualcomm GKI Device",
        "platform": "kalama",
        "ab_partitions": True,
        "virtual_ab": True,
        "dynamic_partitions": True,
        "boot_header_version": 4,
        "page_size": 4096,
        "shipping_api_level": 34,
        "default_defconfig": "gki_defconfig",
    },
    {
        "id": "mediatek_gki",
        "label": "MediaTek Dimensity GKI (arm64 A/B)",
        "codename": "mtk_gki",
        "brand": "mediatek",
        "manufacturer": "mediatek",
        "model": "MediaTek GKI Device",
        "platform": "mt6895",
        "ab_partitions": True,
        "virtual_ab": True,
        "dynamic_partitions": True,
        "boot_header_version": 4,
        "page_size": 4096,
        "shipping_api_level": 33,
        "default_defconfig": "gki_defconfig",
    },
    {
        "id": "legacy_sar",
        "label": "Legacy arm64 SAR / A-Only (Header v2)",
        "codename": "legacy_arm64",
        "brand": "generic",
        "manufacturer": "generic",
        "model": "Legacy ARM64 Device",
        "platform": "sdm845",
        "ab_partitions": False,
        "virtual_ab": False,
        "dynamic_partitions": False,
        "boot_header_version": 2,
        "page_size": 4096,
        "shipping_api_level": 29,
        "default_defconfig": "defconfig",
    },
]

ROM_CATALOG: dict[str, dict[str, str]] = {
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
    "crdroid-10.0": {
        "label": "crDroid 10.x (Android 14)",
        "manifest_url": "https://github.com/crdroidandroid/android.git",
        "branch": "14.0",
        "lunch_prefix": "lineage",
        "target": "bacon",
    },
    "pixelos-15": {
        "label": "PixelOS (Android 15)",
        "manifest_url": "https://github.com/PixelOS-AOSP/manifest.git",
        "branch": "fifteen",
        "lunch_prefix": "aosp",
        "target": "bacon",
    },
    "evox-10": {
        "label": "Evolution X (Android 15)",
        "manifest_url": "https://github.com/Evolution-X/manifest.git",
        "branch": "vic",
        "lunch_prefix": "lineage",
        "target": "evolution",
    },
    "derpfest-15": {
        "label": "DerpFest 15 (Android 15)",
        "manifest_url": "https://github.com/DerpFest-AOSP/manifest.git",
        "branch": "15",
        "lunch_prefix": "lineage",
        "target": "derp",
    },
    "matrixx-11": {
        "label": "Project Matrixx 11 (Android 15)",
        "manifest_url": "https://github.com/ProjectMatrixx/android.git",
        "branch": "15.0",
        "lunch_prefix": "lineage",
        "target": "bacon",
    },
    "risingos-6": {
        "label": "RisingOS 6.x (Android 15)",
        "manifest_url": "https://github.com/RisingTechOSS/android.git",
        "branch": "fifteen",
        "lunch_prefix": "lineage",
        "target": "rising",
    },
    "aosp-15": {
        "label": "Pure AOSP (Android 15)",
        "manifest_url": "https://android.googlesource.com/platform/manifest",
        "branch": "android-15.0.0_r5",
        "lunch_prefix": "aosp",
        "target": "otapackage",
    },
}

RECOVERY_CATALOG: list[dict[str, str]] = [
    {
        "id": "twrp-14.1",
        "label": "TWRP 14.1 (Android 14+)",
        "manifest_url": "https://github.com/minimal-manifest-twrp/platform_manifest_twrp_aosp.git",
        "branch": "twrp-14.1",
        "make_target": "recoveryimage",
    },
    {
        "id": "twrp-12.1",
        "label": "TWRP 12.1 (Android 12/13)",
        "manifest_url": "https://github.com/minimal-manifest-twrp/platform_manifest_twrp_aosp.git",
        "branch": "twrp-12.1",
        "make_target": "recoveryimage",
    },
    {
        "id": "fox_14.1",
        "label": "OrangeFox 14.1",
        "manifest_url": "https://gitlab.com/OrangeFox/Manifest.git",
        "branch": "fox_14.1",
        "make_target": "recoveryimage",
    },
    {
        "id": "fox_12.1",
        "label": "OrangeFox 12.1",
        "manifest_url": "https://gitlab.com/OrangeFox/Manifest.git",
        "branch": "fox_12.1",
        "make_target": "recoveryimage",
    },
    {
        "id": "pbrp-12.1",
        "label": "PitchBlack Recovery (12.1)",
        "manifest_url": "https://github.com/PitchBlackRecoveryProject/manifest_pb.git",
        "branch": "android-12.1",
        "make_target": "pbrp",
    },
    {
        "id": "shrp-12.1",
        "label": "SkyHawk Recovery (SHRP 12.1)",
        "manifest_url": "https://github.com/SKYHAWK-Recovery-Project/platform_manifest_twrp_aosp.git",
        "branch": "shrp-12.1",
        "make_target": "recoveryimage",
    },
]

KSU_OPTIONS: list[dict[str, str]] = [
    {"id": "kernelsu_next", "label": "KernelSU-Next (Recommended)"},
    {"id": "kernelsu", "label": "KernelSU (Official)"},
    {"id": "sukisu", "label": "SukiSU-Ultra"},
    {"id": "none", "label": "None (Stock Kernel)"},
]

KERNEL_DEFCONFIG_PRESETS: list[dict[str, str]] = [
    {"id": "gki_defconfig vendor/kalama_GKI.config vendor/ext_config/moto-kalama.config vendor/ext_config/moto-kalama-gki.config vendor/ext_config/moto-kalama-eqe.config", "label": "Motorola Edge 50 Pro (eqe full GKI+ext_config)"},
    {"id": "gki_defconfig", "label": "GKI Generic (gki_defconfig)"},
    {"id": "vendor/kalama_GKI.config", "label": "Snapdragon 8 Gen 2 GKI (vendor/kalama_GKI.config)"},
    {"id": "vendor/taro_GKI.config", "label": "Snapdragon 8 Gen 1 GKI (vendor/taro_GKI.config)"},
    {"id": "defconfig", "label": "Standard arm64 defconfig"},
]

KERNEL_SOURCE_PRESETS: list[dict[str, str]] = [
    {
        "id": "abhi_sm7550",
        "label": "My Repo: android_kernel_motorola_sm7550 (lts-210)",
        "repo_url": "https://github.com/Abhi-47/android_kernel_motorola_sm7550.git",
        "branch": "kernel-lts-210-correct",
        "defconfig": "gki_defconfig",
    },
    {
        "id": "abhi_sm7550_a17",
        "label": "My Repo: android_kernel_motorola_sm7550_a17 (main)",
        "repo_url": "https://github.com/Abhi-47/android_kernel_motorola_sm7550_a17.git",
        "branch": "main",
        "defconfig": "gki_defconfig",
    },
    {
        "id": "aosp_gki_6_1",
        "label": "AOSP Common GKI 6.1 (android14-6.1)",
        "repo_url": "https://android.googlesource.com/kernel/common",
        "branch": "android14-6.1",
        "defconfig": "gki_defconfig",
    },
    {
        "id": "aosp_gki_5_15",
        "label": "AOSP Common GKI 5.15 (android13-5.15)",
        "repo_url": "https://android.googlesource.com/kernel/common",
        "branch": "android13-5.15",
        "defconfig": "gki_defconfig",
    },
    {
        "id": "aosp_gki_6_6",
        "label": "AOSP Common GKI 6.6 (android15-6.6)",
        "repo_url": "https://android.googlesource.com/kernel/common",
        "branch": "android15-6.6",
        "defconfig": "gki_defconfig",
    },
    {
        "id": "custom_kernel",
        "label": "Custom Git Repo / Local Path",
        "repo_url": "",
        "branch": "main",
        "defconfig": "gki_defconfig",
    },
]

COMPILER_OPTIONS: list[dict[str, str]] = [
    {"id": "llvm", "label": "Clang + LLD (LLVM=1 LLVM_IAS=1)"},
    {"id": "llvm_gnu", "label": "Clang + GNU Binutils (LLVM=1)"},
    {"id": "gcc_lld", "label": "GCC + LLD (LD=ld.lld)"},
]

ROM_TARGETS: list[dict[str, str]] = [
    {"id": "bacon", "label": "bacon (Flashable ROM Zip)"},
    {"id": "otapackage", "label": "otapackage (AOSP OTA Zip)"},
    {"id": "bootimage", "label": "bootimage (Quick Kernel/Ramdisk Test)"},
    {"id": "vendorbootimage", "label": "vendorbootimage (Vendor Boot)"},
    {"id": "recoveryimage", "label": "recoveryimage (Recovery Only)"},
    {"id": "systemimage", "label": "systemimage (System Partition)"},
]

BUILD_VARIANTS: list[dict[str, str]] = [
    {"id": "userdebug", "label": "userdebug (ADB Root + Logs)"},
    {"id": "user", "label": "user (Release / Locked-style)"},
    {"id": "eng", "label": "eng (Engineering Debug)"},
]


def scan_kernel_defconfigs(source_dir: str, arch: str = "arm64") -> list[str]:
    """Scan local kernel tree for selectable defconfig / .config entries."""
    root = Path(source_dir).expanduser()
    cfg_root = root / "arch" / arch / "configs"
    if not cfg_root.exists() or not cfg_root.is_dir():
        return []
    found: list[str] = []
    try:
        for path in sorted(cfg_root.rglob("*")):
            if not path.is_file():
                continue
            rel = path.relative_to(cfg_root).as_posix()
            if rel.endswith(("_defconfig", ".config")) or rel == "defconfig":
                found.append(rel)
    except OSError:
        return []
    return found[:120]


def get_full_catalog(discovered_trees: list[dict[str, object]] | None = None) -> dict[str, object]:
    return {
        "devices": DEVICE_PRESETS,
        "roms": [{"id": k, **v} for k, v in ROM_CATALOG.items()],
        "recoveries": RECOVERY_CATALOG,
        "ksu_options": KSU_OPTIONS,
        "defconfig_presets": KERNEL_DEFCONFIG_PRESETS,
        "kernel_sources": KERNEL_SOURCE_PRESETS,
        "compiler_options": COMPILER_OPTIONS,
        "rom_targets": ROM_TARGETS,
        "build_variants": BUILD_VARIANTS,
        "discovered_trees": discovered_trees or [],
    }
