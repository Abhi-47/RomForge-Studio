# RomForge Studio — Project Memory & Full Session Handoff

> **For future AI chats / contributors:** Read this file first when resuming work on `RomForge-Studio`. It captures the full verified architecture, device/chroot environment, `Abhi-47` tree mapping, HTTP/SSE API surface, hard-won bug fixes, commit history, and safe operating rules from the initial build-out session (`2026-12-31` – `2027-01-02`).

---

## 1. Repository & App Identity
- **GitHub Repository:** `https://github.com/Abhi-47/RomForge-Studio` (public, `main` branch)
- **Local Workspace:** `/home/ubuntu/logs/romforge`
- **Android Application:** `com.romforge.studio` (`android-app/`, Kotlin 2.1.0, Jetpack Compose BOM `2025.05.00`, Material 3, AGP `8.9.0`, Gradle `8.11.1`, `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)
- **Ubuntu Build Engine:** Pure Python 3.12 stdlib daemon (`engine/`, HTTP + SSE on `127.0.0.1:8790`, Bearer token auth at `~/.config/romforge/daemon.token` mode `0600`)
- **CI Workflow:** `.github/workflows/build-apk.yml` (runs Python `unittest` suite on `ubuntu-24.04`, then `./gradlew testDebugUnitTest assembleDebug` on `ubuntu-latest` and uploads `RomForge-Studio.apk`)
- **Extracted Local APK (gitignored):** `/home/ubuntu/logs/romforge/dist/RomForge-Studio.apk` (`17,161,267` bytes as of commit `c41e2db`)

---

## 2. Host Phone & Ubuntu Chroot Environment (Verified)
- **Environment:** Android phone running a rooted Ubuntu `24.04.5 LTS` chroot (`aarch64`, sharing Android's kernel, no `systemd`).
- **Hardware Telemetry Observed:**
  - **CPU / Arch:** `aarch64`, 8 cores (`7–8` reported online)
  - **RAM:** `7,307 MB` total (~`7.1 GiB`)
  - **Swap / zRAM:** `5,119 MB` active (`1,078 MB` used observed on live phone)
  - **Disk:** `225.4 GB` total, ~`176.6 GB` free
- **User & Network Groups (`id ubuntu`):**
  - `uid=10395(ubuntu) gid=10395(ubuntu) groups=10395(ubuntu),27(sudo),3003(aid_inet),3004(aid_net_raw),1018(aid_usb)`
  - **Critical:** Android's kernel enforces `PARANOID_NETWORK` (`aid_inet` = `3003`). Never launch daemon processes with `setpriv --clear-groups` or drop `3003`; always preserve `ubuntu`'s groups via `su - ubuntu`.
- **Ubuntu Packages Installed Locally (`apt-get`):**
  - **Kernel + Core Build Tools (Installed, `missing_kernel_packages = []`):**
    `clang`, `lld`, `llvm`, `bison`, `flex`, `bc`, `cpio`, `lz4`, `device-tree-compiler`, `ccache`, `libssl-dev`, `libelf-dev`, `zlib1g-dev`, `libncurses-dev`, `ninja-build`, `squashfs-tools`, `rsync`, `libxml2-utils`, `zip`, `unzip`, `openssh-client`, plus `~/.local/bin/repo`.
  - **Remaining Optional Packages for Experimental Local Full-ROM Mode (`missing_rom_packages`):**
    `openjdk-17-jdk`, `qemu-user` (full AOSP/LineageOS builds on `aarch64` 8 GB are still recommended via **GitHub Actions** or **Remote SSH** because standard AOSP prebuilts target `linux-x86_64` and require 250+ GB disk / 16–32 GB RAM+swap).

---

## 3. Target Device (`motorola/eqe`) & Auto-Matched `Abhi-47` GitHub Repos
RomForge Studio auto-fetches `Abhi-47` repositories via GitHub REST API (`listUserRepos` in `GitHubDirectClient.kt`) and auto-matches `eqe` / `sm7550` trees (`PresetCatalog.autoMatchRepos`):

| Role | Repository (`Abhi-47/*`) | Branch |
| :--- | :--- | :--- |
| **Device Tree** | `Abhi-47/android_device_motorola_eqe` | `sixteen` |
| **Vendor Tree** | `Abhi-47/proprietary_vendor_motorola_eqe` (also `_a17` on `main`) | `sixteen` |
| **Kernel Tree** | `Abhi-47/android_kernel_motorola_sm7550` (also `_a17` on `main`) | `kernel-lts-210-correct` |
| **Kernel DT / Modules** | `Abhi-47/android_kernel_motorola_sm7550-devicetrees`, `...-modules` | `sixteen` |
| **TWRP Tree** | `Abhi-47/twrp_device_motorola_eqe` (also local at `/home/ubuntu/logs/twrp_device_motorola_eqe`) | `main` |
| **Hardware / WFD / Sepolicy** | `android_hardware_motorola`, `android_device_qcom_wfd`, `proprietary_vendor_qcom_wfd`, `android_device_qcom_sepolicy_vndr` | `sixteen` / `lineage-24.0-caf-sm8450` |

### Verified `eqe` Kernel Defconfig (`android_device_motorola_eqe/BoardConfig.mk`)
- `eqe` does **not** use `vendor/crow_GKI.config`. It uses a multi-fragment config:
  ```text
  gki_defconfig vendor/kalama_GKI.config vendor/ext_config/moto-kalama.config vendor/ext_config/moto-kalama-gki.config vendor/ext_config/moto-kalama-eqe.config
  ```
- `kernel_builder.py` splits `cfg.defconfig` whitespace tokens and `shlex.quote`s each fragment separately so multi-fragment `make` targets work cleanly.

---

## 4. Implemented Features & File Map

### A. Android App (`android-app/app/src/main/java/com/romforge/studio/`)
- **`MainActivity.kt` / `RomForgeApp.kt`:** 5-tab Material 3 dark UI (`Obsidian Forge`), using `.consumeWindowInsets(innerPadding).imePadding()` so the soft keyboard never covers text inputs.
- **`data/Models.kt` & `data/PresetCatalog.kt`:**
  - Offline + live-merged catalog: `4` device presets, `10` ROM bases (LineageOS 22.1/21.0, crDroid 11/10, PixelOS 15, Evolution X, DerpFest 15, Matrixx 11, RisingOS 6, Pure AOSP 15), `6` recoveries (TWRP 14.1/12.1, OrangeFox 14.1/12.1, PitchBlack, SHRP), `4` KSU options (`KernelSU-Next`, `KernelSU`, `SukiSU-Ultra`, `None`), `3` compilers, `6` ROM targets, `3` variants, swap size presets, and `autoMatchRepos` + `buildAutoRoomserviceXml`.
- **`data/LocalPlanGenerator.kt`:** Pure-Kotlin offline fallback generators for Kernel plans, ROM plans, Device Trees, Swap scripts, and GitHub Actions YAML—no feature locks out when the chroot daemon is stopped.
- **`data/LocalDeviceProbe.kt`:** Reads Android RAM/Storage/SoC/Thermals + `smartStartAndPairChroot` (auto-discovers chroot across `/proc/[0-9]*/root` and `/data` via `su`, reads `daemon.token` directly when already online, ignores legacy un-chrooted `/home/ubuntu/...` defaults).
- **`data/EngineClient.kt` & `data/GitHubDirectClient.kt`:** Loopback HTTP + SSE client (`network_security_config.xml` restricts cleartext to `127.0.0.1`/`localhost` only) + direct HTTPS `api.github.com` client for repos, workflows, dispatch, runs, and artifacts.
- **`ui/screens/`:**
  - `DashboardScreen.kt` (Forge): Quick Action tiles, Engine Bridge + **Pair Token (Root)** + inline token paste, live 8 GB telemetry bars, survival profile chips, local tree discovery + inspect, recent jobs.
  - `PipelinesScreen.kt`: Device preset picker + ADB auto-fill, **Kernel + KSU** (with Cloud/Local switch & defconfig scanner), **Custom ROM** (auto-selected `Abhi-47` Device/Vendor/Kernel dropdowns + `roomservice.xml` + `Force local override`), **TWRP / Fox** (GitHub repo + local tree pickers), **Tree Wizard**, and **Auto-Install Missing Modules** button on `NEEDS_SETUP` blockers.
  - `ConsoleScreen.kt`: Live SSE log viewer (`/api/jobs/<id>/stream?tail=400`), ANSI cleanup, search filter, `RamWatchdog` manual Pause/Resume/Cancel, artifact paths.
  - `CloudScreen.kt`: Live `My GitHub Repositories` dropdown, workflow input presets + `Clear Inputs`, `workflow_dispatch`, run status + artifacts viewer, and Remote SSH node tester.
  - `LabScreen.kt`: Chroot pairing & `RamWatchdog` thresholds, Swapfile size picker + setup/teardown scripts, ADB device scan, and Preflight audit with 1-tap **Auto-Install Kernel / ROM Modules**.

### B. Ubuntu Chroot Build Engine (`engine/romforge/`)
- **`server.py` (`127.0.0.1:8790`):** Threaded HTTP + SSE daemon with `0600` Bearer token (`hmac.compare_digest`).
  - `GET`: `/api/health` (public), `/api/telemetry`, `/api/preflight`, `/api/catalog`, `/api/trees/discover`, `/api/adb/devices`, `/api/adb/props`, `/api/jobs`, `/api/jobs/<id>`, `/api/jobs/<id>/logs`, `/api/jobs/<id>/stream`
  - `POST`: `/api/preflight/install`, `/api/swap/plan`, `/api/profile/preview`, `/api/trees/inspect`, `/api/trees/generate`, `/api/builds/kernel/defconfigs`, `/api/builds/kernel/{plan,start}`, `/api/builds/recovery/{plan,start}`, `/api/builds/rom/{plan,start}`, `/api/jobs/<id>/{pause,resume,cancel}`, `/api/cloud/github/{workflows,dispatch,runs,run-jobs,artifacts,template}`, `/api/cloud/ssh/{test,start}`
- **`ram_guard.py` & `job_manager.py`:** `RamWatchdog` polls `MemAvailable`, `SwapFree`, Linux PSI, and sysfs thermal zones every 2s, sending `SIGSTOP`/`SIGCONT` **only** to the build job's own process group (`os.killpg(pgid, ...)`).
- **`build_profiles.py` & `swap_planner.py`:** 8 GB survival env (`MALLOC_ARENA_MAX=2`, `-Xmx1536m -XX:+UseSerialGC`, `-Wl,--no-keep-memory -Wl,--reduce-memory-overheads`, `USE_THINLTO_CACHE=false`, `-j` caps) and non-sparse `dd` fallback for `swapon`.
- **`romforge_ctl.sh`:** `start | stop | restart | status | token` using `nohup setsid ... < /dev/null` and clean `SIGTERM`/`SIGKILL` stop wait.

---

## 5. Hard-Won Fixes & Engineering Rules (Never Regress)
1. **Never call `server.shutdown()` synchronously inside a `SIGTERM` handler** on the thread running `serve_forever()` — it deadlocks and leaves port `8790` stuck (`Address already in use`). Always spawn a daemon thread (`threading.Thread(target=server.shutdown, daemon=True).start()`).
2. **Never put `/*` inside `/** ... */` KDoc comments** (e.g., `/proc/*/root`) — Kotlin supports nested block comments and treats `/*` as opening a nested comment! Use `//` or `/proc/<pid>/root`.
3. **Never use `readlink -f /proc/<pid>/root`** when discovering a chroot rootfs from Android root; on mount-namespaced chroots it resolves back to `/`. Use `/proc/<pid>/root` directly.
4. **Never pass `Authorization` across cross-host HTTP redirects** from `api.github.com` to Azure/S3 artifact blob URLs (`StripAuthRedirectHandler` in `cloud_offload.py`).
5. **Wrap AOSP/TWRP `source build/envsetup.sh` and `lunch` with `set +euo pipefail` ... `set -e`**, because `envsetup.sh` internal probes return non-zero exit codes that abort `set -euo pipefail`.
6. **Always patch `AnyKernel3/anykernel.sh`** (`do.devicecheck=0`, `BLOCK=auto;`, `IS_SLOT_DEVICE=auto;`) before zipping flashable kernel ZIPs.
7. **Never omit `imePadding()` with `enableEdgeToEdge()`** on Compose `Scaffold` roots, or Android soft keyboards hide bottom `OutlinedTextField`s.
8. **Avoid calling `loadJobLogs()` before `streamJobLogs()`** — SSE `/stream?tail=400` already replays the tail, so calling both duplicates log lines.
9. **Keep tests hermetic** (wrap `discover_device_trees` in `try/except OSError` and never assume `/home/ubuntu/...` is readable on GitHub Actions runners).
10. **Never commit secrets** (GitHub PATs or `~/.config/romforge/daemon.token`) into git, docs, or `.git/config`.

---

## 6. Commit & Verification History
- `b5f45b8` — Initial RomForge Studio (Android Compose app + Python 8 GB engine + CI)
- `390384c` — Full audit fixes (SSE dedup, Remote SSH & force-local UI, AnyKernel3/envsetup/swap fixes)
- `e2acb0a` — Hermetic tree discovery & tests across multi-user runners
- `79b9bc5` — Quick-select preset dropdowns, 10 ROMs, defconfig scanner, Dashboard quick tiles
- `aa9c628` — Offline `LocalPlanGenerator`, smart root chroot auto-pair, Kernel source presets
- `935bd13` — Fix nested `/*` inside KDoc in `LocalDeviceProbe.kt`
- `dec71e6` — Root token auto-pairing when online, inline token paste, kernel preflight `409` guard, empty `workflow_dispatch` inputs fix
- `1d6adf3` — Fix `SIGTERM` shutdown deadlock in `server.py` and robust `restart` in `romforge_ctl.sh`
- `da42987` — Fix keyboard `imePadding()` visibility + live `Abhi-47` GitHub repo discovery & auto-selection
- `2cfbeb2` — Add 1-tap `Auto-Install Missing Modules` (`POST /api/preflight/install`) + `eqe` fragmented kernel defconfig
- `c41e2db` — Fix `LLVM_IAS=1` assertion in fragmented defconfig test (**CI Run `53250532532`: `engine-tests` success, `build-apk` success**; local `10/10` Python tests pass in `1.764s`; `MISSING_KERNEL_PKGS_NOW: []`, `KERNEL_PLAN_STATUS: READY`)

---

## 7. Quick Resume Checklist for Next Chat
1. Check daemon status in Ubuntu chroot:
   ```bash
   /home/ubuntu/logs/romforge/engine/romforge_ctl.sh status || /home/ubuntu/logs/romforge/engine/romforge_ctl.sh start
   /home/ubuntu/logs/romforge/engine/romforge_ctl.sh token
   ```
2. Run engine test suite:
   ```bash
   cd /home/ubuntu/logs/romforge/engine && python3 -m unittest discover -s tests -v
   ```
3. **Suggested Next Milestones:**
   - Run a real **Kernel + KernelSU-Next (`eqe` / `android_kernel_motorola_sm7550`)** test compile locally on the 8 GB phone under `RamWatchdog` and inspect output `Image` + `RomForge-Kernel-eqe.zip`.
   - Test a **GitHub Actions Custom ROM (`lineage-22.1` / `crdroid-11.0`)** build using the auto-generated `eqe` `roomservice.xml` (`Abhi-47/android_device_motorola_eqe`, `proprietary_vendor_motorola_eqe`, `android_kernel_motorola_sm7550`).
   - Add an in-app **APK / Zip Output Downloader** & **Fastboot / Recovery Flash Helper** (explicit user-confirmed) once builds produce artifacts.
