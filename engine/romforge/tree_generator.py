"""Scaffold clean Android/LineageOS device trees and roomservice.xml local manifests."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
import re

SAFE_IDENT_RE = re.compile(r"[^a-zA-Z0-9_.-]+")


def _clean_ident(value: str, fallback: str) -> str:
    cleaned = SAFE_IDENT_RE.sub("", value.strip()).lower()
    return cleaned or fallback


@dataclass
class DeviceSpec:
    codename: str
    brand: str = "motorola"
    manufacturer: str = "motorola"
    model: str = "Motorola Device"
    platform: str = "taro"
    rom_prefix: str = "lineage"
    branch: str = "lineage-22.1"
    ab_partitions: bool = True
    virtual_ab: bool = True
    dynamic_partitions: bool = True
    boot_header_version: int = 4
    page_size: int = 4096
    shipping_api_level: int = 34
    device_repo: str = ""
    kernel_repo: str = ""
    vendor_repo: str = ""
    device_branch: str = ""
    kernel_branch: str = ""
    vendor_branch: str = ""


def generate_rom_tree_bundle(
    spec: DeviceSpec,
    output_dir: Path | None = None,
) -> dict[str, object]:
    """Generate starter device tree files + local_manifests/roomservice.xml."""
    codename = _clean_ident(spec.codename, "generic_arm64")
    brand = _clean_ident(spec.brand, "generic")
    manufacturer = _clean_ident(spec.manufacturer, brand)
    prefix = _clean_ident(spec.rom_prefix, "lineage")
    platform = _clean_ident(spec.platform, "generic")

    product_mk_name = f"{prefix}_{codename}.mk"

    android_products_mk = "\n".join([
        "PRODUCT_MAKEFILES := \\",
        f"    $(LOCAL_DIR)/{product_mk_name}",
        "",
        "COMMON_LUNCH_CHOICES := \\",
        f"    {prefix}_{codename}-userdebug \\",
        f"    {prefix}_{codename}-user \\",
        f"    {prefix}_{codename}-eng",
        "",
    ])

    product_mk = "\n".join([
        "$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit_only.mk)",
        "$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)",
        f"$(call inherit-product, device/{brand}/{codename}/device.mk)",
        "",
        f"$(call inherit-product-if-exists, vendor/{prefix}/config/common_full_phone.mk)",
        "",
        f"PRODUCT_NAME := {prefix}_{codename}",
        f"PRODUCT_DEVICE := {codename}",
        f"PRODUCT_BRAND := {brand}",
        f"PRODUCT_MODEL := {spec.model}",
        f"PRODUCT_MANUFACTURER := {manufacturer}",
        "",
        f"PRODUCT_GMS_CLIENTID_BASE := android-{manufacturer}",
        "",
    ])

    board_lines = [
        f"DEVICE_PATH := device/{brand}/{codename}",
        "",
        "# Architecture",
        "TARGET_ARCH := arm64",
        "TARGET_ARCH_VARIANT := armv8-a",
        "TARGET_CPU_ABI := arm64-v8a",
        "TARGET_CPU_VARIANT := generic",
        "",
        f"TARGET_BOARD_PLATFORM := {platform}",
        f"TARGET_BOOTLOADER_BOARD_NAME := {codename}",
        "",
        "# Boot / Kernel",
        f"BOARD_BOOTIMG_HEADER_VERSION := {spec.boot_header_version}",
        f"BOARD_KERNEL_PAGESIZE := {spec.page_size}",
        f"BOARD_MKBOOTIMG_ARGS += --header_version $(BOARD_BOOTIMG_HEADER_VERSION)",
        "BOARD_KERNEL_IMAGE_NAME := Image",
        "TARGET_KERNEL_SOURCE := kernel/" + f"{brand}/{codename}",
        f"TARGET_KERNEL_CONFIG := {codename}_defconfig",
        "",
        "# Partitions",
        f"AB_OTA_UPDATER := {'true' if spec.ab_partitions else 'false'}",
        f"BOARD_USES_RECOVERY_AS_BOOT := {'true' if spec.boot_header_version <= 2 and spec.ab_partitions else 'false'}",
        "BOARD_USES_METADATA_PARTITION := true",
        "BOARD_BUILD_SYSTEM_ROOT_IMAGE := false",
        "",
        "# Verified Boot (customize keys/flags for your device)",
        "BOARD_AVB_ENABLE := true",
        "BOARD_AVB_MAKE_VBMETA_IMAGE_ARGS += --flags 3",
        "",
        "# Proprietary vendor",
        f"-include vendor/{brand}/{codename}/BoardConfigVendor.mk",
        "",
    ]
    board_config_mk = "\n".join(board_lines)

    device_mk_lines = [
        "# Inherit proprietary blobs if present",
        f"$(call inherit-product-if-exists, vendor/{brand}/{codename}/{codename}-vendor.mk)",
        "",
        f"PRODUCT_SHIPPING_API_LEVEL := {spec.shipping_api_level}",
        "PRODUCT_USE_DYNAMIC_PARTITIONS := " + ("true" if spec.dynamic_partitions else "false"),
    ]
    if spec.virtual_ab:
        device_mk_lines.extend([
            "$(call inherit-product, $(SRC_TARGET_DIR)/product/virtual_ab_ota.mk)",
        ])
    if spec.ab_partitions:
        device_mk_lines.extend([
            "",
            "AB_OTA_PARTITIONS += \\",
            "    boot \\",
            "    dtbo \\",
            "    system \\",
            "    system_ext \\",
            "    product \\",
            "    vendor \\",
            "    vendor_boot",
        ])
    device_mk_lines.append("")
    device_mk = "\n".join(device_mk_lines)

    def repo_entry(repo_url_or_slug: str, dest: str, rev_override: str = "") -> str:
        val = repo_url_or_slug.strip()
        if not val:
            return f'  <!-- TODO: add {dest} project -->'
        if val.startswith("https://github.com/"):
            val = val[len("https://github.com/"):].rstrip("/")
        if val.endswith(".git"):
            val = val[:-4]
        rev = rev_override.strip() or spec.branch
        return f'  <project name="{val}" path="{dest}" remote="github" revision="{rev}" />'

    roomservice_lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        "<manifest>",
        '  <remote name="github" fetch="https://github.com/" />',
        repo_entry(spec.device_repo or f"Abhi-47/android_device_{brand}_{codename}", f"device/{brand}/{codename}", spec.device_branch),
        repo_entry(spec.kernel_repo or f"Abhi-47/android_kernel_{brand}_{codename}", f"kernel/{brand}/{codename}", spec.kernel_branch),
        repo_entry(spec.vendor_repo or f"Abhi-47/proprietary_vendor_{brand}_{codename}", f"vendor/{brand}/{codename}", spec.vendor_branch),
        "</manifest>",
        "",
    ]
    roomservice_xml = "\n".join(roomservice_lines)

    files = {
        "AndroidProducts.mk": android_products_mk,
        product_mk_name: product_mk,
        "BoardConfig.mk": board_config_mk,
        "device.mk": device_mk,
        "roomservice.xml": roomservice_xml,
    }

    written_paths: list[str] = []
    if output_dir is not None:
        output_dir.mkdir(parents=True, exist_ok=True)
        for rel_name, content in files.items():
            target = output_dir / rel_name
            target.write_text(content, encoding="utf-8")
            written_paths.append(str(target))

    return {
        "codename": codename,
        "brand": brand,
        "lunch_target": f"{prefix}_{codename}-userdebug",
        "files": files,
        "written_paths": written_paths,
    }
