package com.romforge.studio.data

import org.json.JSONArray
import org.json.JSONObject

data class SelectOption(
    val id: String,
    val label: String,
    val subtitle: String = "",
)

data class DevicePreset(
    val id: String,
    val label: String,
    val codename: String,
    val brand: String,
    val manufacturer: String,
    val model: String,
    val platform: String,
    val abPartitions: Boolean,
    val virtualAb: Boolean,
    val dynamicPartitions: Boolean,
    val bootHeaderVersion: Int,
    val shippingApiLevel: Int,
    val defaultDefconfig: String,
)

data class RomPreset(
    val id: String,
    val label: String,
    val manifestUrl: String,
    val branch: String,
    val lunchPrefix: String,
    val defaultTarget: String,
)

data class RecoveryPreset(
    val id: String,
    val label: String,
    val manifestUrl: String,
    val branch: String,
    val makeTarget: String,
)

data class KernelSourcePreset(
    val id: String,
    val label: String,
    val repoUrl: String,
    val branch: String,
    val defconfig: String,
)

data class CatalogData(
    val devices: List<DevicePreset>,
    val roms: List<RomPreset>,
    val recoveries: List<RecoveryPreset>,
    val ksuOptions: List<SelectOption>,
    val defconfigs: List<SelectOption>,
    val kernelSources: List<KernelSourcePreset>,
    val compilers: List<SelectOption>,
    val romTargets: List<SelectOption>,
    val buildVariants: List<SelectOption>,
)

object PresetCatalog {
    val defaultDevices = listOf(
        DevicePreset("motorola_eqe", "Motorola Edge 50 Pro (eqe)", "eqe", "motorola", "motorola", "Motorola Edge 50 Pro", "crow", true, true, true, 4, 34, "vendor/crow_GKI.config"),
        DevicePreset("qualcomm_gki", "Qualcomm Modern GKI (arm64 A/B)", "qcom_gki", "qualcomm", "qualcomm", "Qualcomm GKI Device", "kalama", true, true, true, 4, 34, "gki_defconfig"),
        DevicePreset("mediatek_gki", "MediaTek Dimensity GKI (arm64 A/B)", "mtk_gki", "mediatek", "mediatek", "MediaTek GKI Device", "mt6895", true, true, true, 4, 33, "gki_defconfig"),
        DevicePreset("legacy_sar", "Legacy arm64 SAR / A-Only", "legacy_arm64", "generic", "generic", "Legacy ARM64 Device", "sdm845", false, false, false, 2, 29, "defconfig"),
    )

    val defaultRoms = listOf(
        RomPreset("lineage-22.1", "LineageOS 22.1 (Android 15)", "https://github.com/LineageOS/android.git", "lineage-22.1", "lineage", "bacon"),
        RomPreset("lineage-21.0", "LineageOS 21.0 (Android 14)", "https://github.com/LineageOS/android.git", "lineage-21.0", "lineage", "bacon"),
        RomPreset("crdroid-11.0", "crDroid 11.x (Android 15)", "https://github.com/crdroidandroid/android.git", "15.0", "lineage", "bacon"),
        RomPreset("crdroid-10.0", "crDroid 10.x (Android 14)", "https://github.com/crdroidandroid/android.git", "14.0", "lineage", "bacon"),
        RomPreset("pixelos-15", "PixelOS (Android 15)", "https://github.com/PixelOS-AOSP/manifest.git", "fifteen", "aosp", "bacon"),
        RomPreset("evox-10", "Evolution X (Android 15)", "https://github.com/Evolution-X/manifest.git", "vic", "lineage", "evolution"),
        RomPreset("derpfest-15", "DerpFest 15 (Android 15)", "https://github.com/DerpFest-AOSP/manifest.git", "15", "lineage", "derp"),
        RomPreset("matrixx-11", "Project Matrixx 11 (Android 15)", "https://github.com/ProjectMatrixx/android.git", "15.0", "lineage", "bacon"),
        RomPreset("risingos-6", "RisingOS 6.x (Android 15)", "https://github.com/RisingTechOSS/android.git", "fifteen", "lineage", "rising"),
        RomPreset("aosp-15", "Pure AOSP (Android 15)", "https://android.googlesource.com/platform/manifest", "android-15.0.0_r5", "aosp", "otapackage"),
    )

    val defaultRecoveries = listOf(
        RecoveryPreset("twrp-14.1", "TWRP 14.1 (Android 14+)", "https://github.com/minimal-manifest-twrp/platform_manifest_twrp_aosp.git", "twrp-14.1", "recoveryimage"),
        RecoveryPreset("twrp-12.1", "TWRP 12.1 (Android 12/13)", "https://github.com/minimal-manifest-twrp/platform_manifest_twrp_aosp.git", "twrp-12.1", "recoveryimage"),
        RecoveryPreset("fox_14.1", "OrangeFox 14.1", "https://gitlab.com/OrangeFox/Manifest.git", "fox_14.1", "recoveryimage"),
        RecoveryPreset("fox_12.1", "OrangeFox 12.1", "https://gitlab.com/OrangeFox/Manifest.git", "fox_12.1", "recoveryimage"),
        RecoveryPreset("pbrp-12.1", "PitchBlack Recovery (12.1)", "https://github.com/PitchBlackRecoveryProject/manifest_pb.git", "android-12.1", "pbrp"),
        RecoveryPreset("shrp-12.1", "SkyHawk Recovery (SHRP 12.1)", "https://github.com/SKYHAWK-Recovery-Project/platform_manifest_twrp_aosp.git", "shrp-12.1", "recoveryimage"),
    )

    val defaultKsuOptions = listOf(
        SelectOption("kernelsu_next", "KernelSU-Next (Recommended)"),
        SelectOption("kernelsu", "KernelSU (Official)"),
        SelectOption("sukisu", "SukiSU-Ultra"),
        SelectOption("none", "None (Stock Kernel)"),
    )

    val defaultDefconfigs = listOf(
        SelectOption("gki_defconfig", "GKI Generic (gki_defconfig)"),
        SelectOption("vendor/crow_GKI.config", "Motorola Edge 50 Pro (vendor/crow_GKI.config)"),
        SelectOption("vendor/kalama_GKI.config", "Snapdragon 8 Gen 2 (vendor/kalama_GKI.config)"),
        SelectOption("vendor/taro_GKI.config", "Snapdragon 8 Gen 1 (vendor/taro_GKI.config)"),
        SelectOption("defconfig", "Standard arm64 defconfig"),
    )

    val defaultKernelSources = listOf(
        KernelSourcePreset("aosp_gki_6_1", "AOSP Common GKI 6.1 (android14-6.1)", "https://android.googlesource.com/kernel/common", "android14-6.1", "gki_defconfig"),
        KernelSourcePreset("aosp_gki_5_15", "AOSP Common GKI 5.15 (android13-5.15)", "https://android.googlesource.com/kernel/common", "android13-5.15", "gki_defconfig"),
        KernelSourcePreset("aosp_gki_6_6", "AOSP Common GKI 6.6 (android15-6.6)", "https://android.googlesource.com/kernel/common", "android15-6.6", "gki_defconfig"),
        KernelSourcePreset("custom_kernel", "Custom Git Repo / Local Path", "", "main", "gki_defconfig"),
    )

    val defaultCompilers = listOf(
        SelectOption("llvm", "Clang + LLD (LLVM=1 LLVM_IAS=1)"),
        SelectOption("llvm_gnu", "Clang + GNU Binutils (LLVM=1)"),
        SelectOption("gcc_lld", "GCC + LLD (LD=ld.lld)"),
    )

    val defaultRomTargets = listOf(
        SelectOption("bacon", "bacon (Flashable ROM Zip)"),
        SelectOption("otapackage", "otapackage (AOSP OTA Zip)"),
        SelectOption("bootimage", "bootimage (Quick Boot Test)"),
        SelectOption("vendorbootimage", "vendorbootimage (Vendor Boot)"),
        SelectOption("recoveryimage", "recoveryimage (Recovery Only)"),
        SelectOption("systemimage", "systemimage (System Partition)"),
    )

    val defaultBuildVariants = listOf(
        SelectOption("userdebug", "userdebug (ADB Root + Logs)"),
        SelectOption("user", "user (Release Build)"),
        SelectOption("eng", "eng (Engineering Debug)"),
    )

    val swapSizeOptions = listOf(
        SelectOption("8", "8 GB Swap (Kernel builds)"),
        SelectOption("16", "16 GB Swap (TWRP / Recovery)"),
        SelectOption("24", "24 GB Swap (Experimental Local ROM)"),
        SelectOption("32", "32 GB Swap (Heavy Linking)"),
    )

    val quickRepos = listOf(
        "Abhi-47/twrp_device_motorola_eqe",
        "Abhi-47/RomForge-Studio",
    )

    val workflowInputPresets = listOf(
        SelectOption("none", "No extra inputs (use workflow defaults)"),
        SelectOption(
            "lineage_eqe",
            "eqe · LineageOS 22.1 (bacon)",
            "codename=eqe\nmanifest_url=https://github.com/LineageOS/android.git\nmanifest_branch=lineage-22.1\nlunch_target=lineage_eqe-userdebug\nmake_target=bacon",
        ),
        SelectOption(
            "crdroid_eqe",
            "eqe · crDroid 11 (bacon)",
            "codename=eqe\nmanifest_url=https://github.com/crdroidandroid/android.git\nmanifest_branch=15.0\nlunch_target=lineage_eqe-userdebug\nmake_target=bacon",
        ),
        SelectOption(
            "boot_eqe",
            "eqe · Quick bootimage test",
            "codename=eqe\nmanifest_url=https://github.com/LineageOS/android.git\nmanifest_branch=lineage-22.1\nlunch_target=lineage_eqe-userdebug\nmake_target=bootimage",
        ),
    )

    fun defaults(): CatalogData = CatalogData(
        devices = defaultDevices,
        roms = defaultRoms,
        recoveries = defaultRecoveries,
        ksuOptions = defaultKsuOptions,
        defconfigs = defaultDefconfigs,
        kernelSources = defaultKernelSources,
        compilers = defaultCompilers,
        romTargets = defaultRomTargets,
        buildVariants = defaultBuildVariants,
    )

    fun parseServerCatalog(obj: JSONObject): CatalogData {
        fun optionsFrom(arr: JSONArray?, fallback: List<SelectOption>): List<SelectOption> {
            if (arr == null || arr.length() == 0) return fallback
            return buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(SelectOption(o.optString("id"), o.optString("label")))
                }
            }.ifEmpty { fallback }
        }

        val devArr = obj.optJSONArray("devices")
        val devices = if (devArr == null || devArr.length() == 0) defaultDevices else buildList {
            for (i in 0 until devArr.length()) {
                val d = devArr.optJSONObject(i) ?: continue
                add(
                    DevicePreset(
                        id = d.optString("id"),
                        label = d.optString("label"),
                        codename = d.optString("codename"),
                        brand = d.optString("brand"),
                        manufacturer = d.optString("manufacturer"),
                        model = d.optString("model"),
                        platform = d.optString("platform"),
                        abPartitions = d.optBoolean("ab_partitions", true),
                        virtualAb = d.optBoolean("virtual_ab", true),
                        dynamicPartitions = d.optBoolean("dynamic_partitions", true),
                        bootHeaderVersion = d.optInt("boot_header_version", 4),
                        shippingApiLevel = d.optInt("shipping_api_level", 34),
                        defaultDefconfig = d.optString("default_defconfig", "gki_defconfig"),
                    )
                )
            }
        }

        val romArr = obj.optJSONArray("roms")
        val roms = if (romArr == null || romArr.length() == 0) defaultRoms else buildList {
            for (i in 0 until romArr.length()) {
                val r = romArr.optJSONObject(i) ?: continue
                add(
                    RomPreset(
                        id = r.optString("id"),
                        label = r.optString("label"),
                        manifestUrl = r.optString("manifest_url"),
                        branch = r.optString("branch"),
                        lunchPrefix = r.optString("lunch_prefix"),
                        defaultTarget = r.optString("target"),
                    )
                )
            }
        }

        val recArr = obj.optJSONArray("recoveries")
        val recoveries = if (recArr == null || recArr.length() == 0) defaultRecoveries else buildList {
            for (i in 0 until recArr.length()) {
                val r = recArr.optJSONObject(i) ?: continue
                add(
                    RecoveryPreset(
                        id = r.optString("id"),
                        label = r.optString("label"),
                        manifestUrl = r.optString("manifest_url"),
                        branch = r.optString("branch"),
                        makeTarget = r.optString("make_target", "recoveryimage"),
                    )
                )
            }
        }

        val ksArr = obj.optJSONArray("kernel_sources")
        val kernelSources = if (ksArr == null || ksArr.length() == 0) defaultKernelSources else buildList {
            for (i in 0 until ksArr.length()) {
                val k = ksArr.optJSONObject(i) ?: continue
                add(
                    KernelSourcePreset(
                        id = k.optString("id"),
                        label = k.optString("label"),
                        repoUrl = k.optString("repo_url"),
                        branch = k.optString("branch"),
                        defconfig = k.optString("defconfig", "gki_defconfig"),
                    )
                )
            }
        }

        return CatalogData(
            devices = devices,
            roms = roms,
            recoveries = recoveries,
            ksuOptions = optionsFrom(obj.optJSONArray("ksu_options"), defaultKsuOptions),
            defconfigs = optionsFrom(obj.optJSONArray("defconfig_presets"), defaultDefconfigs),
            kernelSources = kernelSources,
            compilers = optionsFrom(obj.optJSONArray("compiler_options"), defaultCompilers),
            romTargets = optionsFrom(obj.optJSONArray("rom_targets"), defaultRomTargets),
            buildVariants = optionsFrom(obj.optJSONArray("build_variants"), defaultBuildVariants),
        )
    }
}
