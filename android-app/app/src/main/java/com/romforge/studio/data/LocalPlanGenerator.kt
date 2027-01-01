package com.romforge.studio.data

/**
 * Pure-Kotlin offline fallback generators so Dry-Run Plans, Device Trees, Swap Scripts,
 * and GitHub Actions Workflows work immediately even before starting the Ubuntu chroot daemon.
 */
object LocalPlanGenerator {

    fun buildKernelPlanOffline(
        codename: String,
        defconfig: String,
        repoUrl: String,
        branch: String,
        localDir: String,
        compilerMode: String,
        enableKsu: String,
        packageAk3: Boolean,
        disableThinLto: Boolean,
        tele: SystemTelemetry,
    ): BuildPlanPreview {
        val cleanCode = codename.ifBlank { "device" }
        val jobs = (tele.cpuCores.coerceAtMost(3)).coerceAtLeast(1)
        val makePrefix = when (compilerMode) {
            "llvm" -> "make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1"
            "llvm_gnu" -> "make O=out ARCH=arm64 LLVM=1"
            else -> "make O=out ARCH=arm64 LD=ld.lld"
        }
        val ksuUrl = when (enableKsu) {
            "kernelsu" -> "https://raw.githubusercontent.com/tiann/KernelSU/main/kernel/setup.sh"
            "kernelsu_next" -> "https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next/next/kernel/setup.sh"
            "sukisu" -> "https://raw.githubusercontent.com/SukiSU-Ultra/SukiSU-Ultra/main/kernel/setup.sh"
            else -> ""
        }
        val script = buildString {
            appendLine("#!/usr/bin/env bash")
            appendLine("set -euo pipefail")
            if (localDir.isNotBlank()) {
                appendLine("cd ${localDir.trim()}")
            } else if (repoUrl.isNotBlank()) {
                appendLine("git clone --depth=1 -b ${branch.ifBlank { "main" }} ${repoUrl.trim()} kernel-$cleanCode")
                appendLine("cd kernel-$cleanCode")
            } else {
                appendLine("# Set a Kernel Git Repo URL or Local Source Dir first")
                appendLine("exit 1")
            }
            if (ksuUrl.isNotEmpty()) {
                appendLine("curl -LSs $ksuUrl | bash -s -")
            }
            appendLine("$makePrefix $defconfig")
            if (disableThinLto) {
                appendLine("[ -x scripts/config ] && scripts/config --file out/.config -d LTO_CLANG_THIN -d LTO_CLANG_FULL -e LTO_NONE || true")
            }
            if (ksuUrl.isNotEmpty()) {
                appendLine("[ -x scripts/config ] && scripts/config --file out/.config -e KSU -e KPROBES -e HAVE_KPROBES -e KPROBE_EVENTS || true")
            }
            appendLine("$makePrefix olddefconfig")
            appendLine("MALLOC_ARENA_MAX=2 $makePrefix -j$jobs")
            if (packageAk3) {
                appendLine("git clone --depth=1 https://github.com/osm0sis/AnyKernel3.git ak3")
                appendLine("sed -i 's/^do.devicecheck=.*/do.devicecheck=0/' ak3/anykernel.sh || true")
                appendLine("cp out/arch/arm64/boot/Image* ak3/")
                appendLine("(cd ak3 && zip -r9 ../RomForge-Kernel-$cleanCode.zip . -x '.git/*' 'README.md')")
            }
        }
        val warnings = buildList {
            if (repoUrl.isBlank() && localDir.isBlank()) add("No kernel repo URL or local source path selected.")
            if (tele.memory.swapTotalMb < 4096) add("Active swap is ${tele.memory.swapTotalMb} MB; 8 GB swap recommended for local kernel builds.")
            add("Generated offline in Android app. Start Ubuntu daemon to execute locally, or use GitHub Actions mode.")
        }
        return BuildPlanPreview(
            pipeline = "kernel (offline preview)",
            workDir = "~/romforge-workspaces/kernel-$cleanCode",
            jobs = jobs,
            notes = listOf("Jobs capped at -j$jobs for 8 GB RAM", "MALLOC_ARENA_MAX=2", if (disableThinLto) "ThinLTO disabled" else "ThinLTO enabled"),
            feasibility = FeasibilityInfo(
                status = "READY_WITH_WARNINGS",
                canProceedLocal = repoUrl.isNotBlank() || localDir.isNotBlank(),
                recommendedMode = "cloud_github",
                warnings = warnings,
                summary = "Offline dry-run plan ready. Start Ubuntu daemon to run locally, or dispatch on GitHub Actions.",
            ),
            script = script,
        )
    }

    fun buildRomPlanOffline(
        codename: String,
        rom: RomPreset,
        target: String,
        variant: String,
        executionMode: String,
        manifestOverride: String,
        branchOverride: String,
        tele: SystemTelemetry,
    ): BuildPlanPreview {
        val mUrl = manifestOverride.ifBlank { rom.manifestUrl }
        val mBranch = branchOverride.ifBlank { rom.branch }
        val lunch = "${rom.lunchPrefix}_${codename.ifBlank { "eqe" }}-$variant"
        val script = buildString {
            appendLine("#!/usr/bin/env bash")
            appendLine("set -euo pipefail")
            appendLine("mkdir -p rom-$codename/.repo/local_manifests && cd rom-$codename")
            appendLine("repo init --depth=1 -u $mUrl -b $mBranch --git-lfs --no-clone-bundle")
            appendLine("repo sync -c --force-sync --no-tags --no-clone-bundle -j2")
            appendLine("set +euo pipefail && source build/envsetup.sh && lunch $lunch && set -e")
            appendLine("NINJA_ARGS='-j1' _JAVA_OPTIONS='-Xmx1536m -XX:+UseSerialGC' MALLOC_ARENA_MAX=2 m -j1 $target")
        }
        val isCloud = executionMode != "local_8gb_extreme"
        return BuildPlanPreview(
            pipeline = "rom (offline preview)",
            workDir = "~/romforge-workspaces/rom-${rom.id}-$codename",
            jobs = 1,
            notes = listOf("Lunch: $lunch", "Shallow --depth=1 sync", "8 GB survival flags: -j1, -Xmx1536m SerialGC, MALLOC_ARENA_MAX=2"),
            feasibility = FeasibilityInfo(
                status = if (isCloud) "READY_CLOUD" else "CLOUD_RECOMMENDED",
                canProceedLocal = isCloud,
                recommendedMode = "cloud_github",
                blockers = if (isCloud) emptyList() else listOf(
                    "Full AOSP/LineageOS source builds need x86_64 prebuilts/emulation and >=16 GB swap (${tele.memory.swapTotalMb} MB active).",
                ),
                summary = if (isCloud) "Ready for GitHub Actions / Remote SSH offload." else "Cloud Offload recommended on 8 GB aarch64.",
            ),
            script = script,
        )
    }

    fun buildTreeOffline(
        codename: String,
        brand: String,
        model: String,
        platform: String,
        headerVer: Int,
        prefix: String,
    ): TreeBundleResult {
        val c = codename.lowercase().ifBlank { "eqe" }
        val b = brand.lowercase().ifBlank { "motorola" }
        val p = platform.lowercase().ifBlank { "crow" }
        val pf = prefix.lowercase().ifBlank { "lineage" }
        val productMk = "${pf}_$c.mk"
        val files = mapOf(
            "AndroidProducts.mk" to "PRODUCT_MAKEFILES := \\\n    \$(LOCAL_DIR)/$productMk\n\nCOMMON_LUNCH_CHOICES := \\\n    ${pf}_$c-userdebug\n",
            productMk to "\$(call inherit-product, \$(SRC_TARGET_DIR)/product/core_64_bit_only.mk)\n\$(call inherit-product, device/$b/$c/device.mk)\nPRODUCT_NAME := ${pf}_$c\nPRODUCT_DEVICE := $c\nPRODUCT_BRAND := $b\nPRODUCT_MODEL := $model\n",
            "BoardConfig.mk" to "TARGET_ARCH := arm64\nTARGET_ARCH_VARIANT := armv8-a\nTARGET_CPU_ABI := arm64-v8a\nTARGET_BOARD_PLATFORM := $p\nBOARD_BOOTIMG_HEADER_VERSION := $headerVer\nBOARD_KERNEL_PAGESIZE := 4096\nAB_OTA_UPDATER := true\n",
            "device.mk" to "PRODUCT_USE_DYNAMIC_PARTITIONS := true\n\$(call inherit-product, \$(SRC_TARGET_DIR)/product/virtual_ab_ota.mk)\n",
            "roomservice.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<manifest>\n  <remote name=\"github\" fetch=\"https://github.com/\" />\n  <project name=\"Abhi-47/android_device_${b}_$c\" path=\"device/$b/$c\" remote=\"github\" revision=\"$pf-22.1\" />\n</manifest>\n",
        )
        return TreeBundleResult(
            codename = c,
            brand = b,
            lunchTarget = "${pf}_$c-userdebug",
            files = files,
            writtenPaths = emptyList(),
        )
    }

    fun buildSwapOffline(sizeGb: Int): SwapPlanResult {
        val mb = sizeGb * 1024
        val setup = """
            #!/usr/bin/env bash
            set -euo pipefail
            SWAP_FILE=/swapfile.romforge
            SIZE_MB=$mb
            if ! grep -Fq "${'$'}SWAP_FILE" /proc/swaps; then
              sudo fallocate -l "${'$'}{SIZE_MB}M" "${'$'}SWAP_FILE" || sudo dd if=/dev/zero of="${'$'}SWAP_FILE" bs=1M count="${'$'}SIZE_MB" status=progress
              sudo chmod 600 "${'$'}SWAP_FILE" && sudo mkswap "${'$'}SWAP_FILE"
              if ! sudo swapon -p 10 "${'$'}SWAP_FILE" 2>/dev/null; then
                sudo rm -f "${'$'}SWAP_FILE"
                sudo dd if=/dev/zero of="${'$'}SWAP_FILE" bs=1M count="${'$'}SIZE_MB" status=progress
                sudo chmod 600 "${'$'}SWAP_FILE" && sudo mkswap "${'$'}SWAP_FILE" && sudo swapon -p 10 "${'$'}SWAP_FILE"
              fi
            fi
            sudo sysctl -w vm.swappiness=100 vm.vfs_cache_pressure=50 vm.page-cluster=0 >/dev/null || true
            free -h
        """.trimIndent()
        val teardown = """
            #!/usr/bin/env bash
            set -euo pipefail
            sudo swapoff /swapfile.romforge || true
            sudo rm -f /swapfile.romforge
            free -h
        """.trimIndent()
        return SwapPlanResult(
            recommendedTotalGb = sizeGb,
            additionalGb = sizeGb,
            needsSwap = true,
            setupScript = setup,
            teardownScript = teardown,
        )
    }

    fun renderRomWorkflowYaml(codename: String, manifestUrl: String, branch: String, lunch: String, target: String): String = """
name: Build Custom ROM ($codename)

on:
  workflow_dispatch:
    inputs:
      codename:
        default: '$codename'
      manifest_url:
        default: '$manifestUrl'
      manifest_branch:
        default: '$branch'
      lunch_target:
        default: '$lunch'
      make_target:
        default: '$target'

jobs:
  build-rom:
    runs-on: ubuntu-22.04
    timeout-minutes: 360
    steps:
      - name: Maximize disk & add 16G swap
        run: |
          sudo rm -rf /usr/share/dotnet /usr/local/lib/android /opt/ghc /opt/hostedtoolcache/CodeQL /usr/local/share/boost /usr/local/share/powershell /usr/local/graalvm /usr/local/.ghcup /usr/share/swift /opt/az
          sudo fallocate -l 16G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
      - name: Install build deps
        run: |
          sudo apt-get update && sudo apt-get install -y --no-install-recommends bc bison build-essential ccache cpio curl flex g++-multilib gcc-multilib git git-lfs gnupg gperf lib32ncurses5-dev lib32readline-dev lib32z1-dev libelf-dev liblz4-tool libncurses5-dev libsdl1.2-dev libssl-dev libxml2-utils lz4 python3 rsync schedtool squashfs-tools xsltproc zip zlib1g-dev
          mkdir -p "${'$'}HOME/.local/bin" && curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o "${'$'}HOME/.local/bin/repo" && chmod +x "${'$'}HOME/.local/bin/repo"
          echo "${'$'}HOME/.local/bin" >> "${'$'}GITHUB_PATH"
      - uses: actions/checkout@v4
        with:
          path: local_repo
      - name: Sync & Build ROM
        run: |
          mkdir -p "${'$'}RUNNER_TEMP/rom/.repo/local_manifests" && cd "${'$'}RUNNER_TEMP/rom"
          repo init --depth=1 -u "${'$'}{{ inputs.manifest_url }}" -b "${'$'}{{ inputs.manifest_branch }}" --git-lfs --no-clone-bundle
          [ -f "${'$'}GITHUB_WORKSPACE/local_repo/roomservice.xml" ] && cp "${'$'}GITHUB_WORKSPACE/local_repo/roomservice.xml" .repo/local_manifests/
          repo sync -c --force-sync --no-tags --no-clone-bundle -j"${'$'}(nproc)" && rm -rf .repo/project-objects
          set +euo pipefail && source build/envsetup.sh && lunch "${'$'}{{ inputs.lunch_target }}" && set -e
          mka "${'$'}{{ inputs.make_target }}"
      - uses: actions/upload-artifact@v4
        with:
          name: RomForge-${'$'}{{ inputs.codename }}
          path: ${'$'}{{ runner.temp }}/rom/out/target/product/${'$'}{{ inputs.codename }}/*.zip
    """.trimIndent()

    fun renderKernelWorkflowYaml(codename: String, repoUrl: String, branch: String, defconfig: String, enableKsu: String): String = """
name: Build Kernel ($codename)

on:
  workflow_dispatch:
    inputs:
      codename:
        default: '$codename'
      kernel_repo:
        default: '$repoUrl'
      kernel_branch:
        default: '$branch'
      defconfig:
        default: '$defconfig'
      enable_ksu:
        default: '$enableKsu'

jobs:
  build-kernel:
    runs-on: ubuntu-24.04
    steps:
      - name: Install Clang/LLVM deps
        run: sudo apt-get update && sudo apt-get install -y --no-install-recommends bc bison build-essential clang cpio flex git libelf-dev libssl-dev lld llvm lz4 python3 zip zlib1g-dev
      - name: Clone & Compile + AnyKernel3
        run: |
          git clone --depth=1 -b "${'$'}{{ inputs.kernel_branch }}" "${'$'}{{ inputs.kernel_repo }}" kernel_src && cd kernel_src
          [ "${'$'}{{ inputs.enable_ksu }}" = "kernelsu_next" ] && curl -LSs https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next/next/kernel/setup.sh | bash -s -
          [ "${'$'}{{ inputs.enable_ksu }}" = "kernelsu" ] && curl -LSs https://raw.githubusercontent.com/tiann/KernelSU/main/kernel/setup.sh | bash -s -
          [ "${'$'}{{ inputs.enable_ksu }}" = "sukisu" ] && curl -LSs https://raw.githubusercontent.com/SukiSU-Ultra/SukiSU-Ultra/main/kernel/setup.sh | bash -s -
          make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 "${'$'}{{ inputs.defconfig }}"
          [ "${'$'}{{ inputs.enable_ksu }}" != "none" ] && [ -x scripts/config ] && scripts/config --file out/.config -e KSU -e KPROBES -e HAVE_KPROBES -e KPROBE_EVENTS && make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 olddefconfig
          make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 -j"${'$'}(nproc)"
          git clone --depth=1 https://github.com/osm0sis/AnyKernel3.git ../ak3 && sed -i 's/^do.devicecheck=.*/do.devicecheck=0/' ../ak3/anykernel.sh || true
          cp out/arch/arm64/boot/Image* ../ak3/ && mkdir -p ../dist
          (cd ../ak3 && zip -r9 "../dist/RomForge-Kernel-${'$'}{{ inputs.codename }}.zip" . -x ".git/*" "README.md")
      - uses: actions/upload-artifact@v4
        with:
          name: RomForge-Kernel-${'$'}{{ inputs.codename }}
          path: dist/*.zip
    """.trimIndent()
}
