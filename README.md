# RomForge Studio — Hybrid Custom ROM & Kernel Builder for 8 GB ARM64 Devices

> **Full Session Context & Handoff:** See [PROJECT_MEMORY.md](PROJECT_MEMORY.md) for verified hardware specs, `Abhi-47` repo mapping, HTTP/SSE API reference, bug-fix history, and resume checklist.

RomForge Studio combines a **native Kotlin / Jetpack Compose Android app** (`android-app/`) with an **Ubuntu chroot build engine** (`engine/`) and **GitHub Actions / Remote SSH cloud offload** so you can build Android Kernels (+ KernelSU / AnyKernel3), TWRP/OrangeFox recoveries, device trees, and full Custom ROMs (LineageOS / crDroid / AOSP) from an 8 GB RAM `aarch64` phone.

## Architecture

1. **Android App (`android-app/`)**: `com.romforge.studio` (Jetpack Compose + Material 3)
   - **Forge (Dashboard):** Real-time RAM, Swap/zRAM, PSI pressure, SoC temperature, storage telemetry, 8 GB survival profile switcher, root/terminal chroot engine bridge, and auto-discovered device trees (e.g. `twrp_device_motorola_eqe`).
   - **Pipelines:**
     - **Kernel + KernelSU + AnyKernel3:** Native `aarch64` `LLVM=1` compilation with ThinLTO disabled, `-j` thread capping, and flashable ZIP output.
     - **Custom ROM Source:** Supports **Cloud Offload** (GitHub Actions / Remote SSH x86_64) and **Experimental Local 8 GB Mode** (with explicit feasibility gate, shallow `--depth=1` sync, `.repo` pruning, staged compile, and `SerialGC` + `--no-keep-memory` linker flags).
     - **Recovery Builder (TWRP/OrangeFox):** Device tree inspection, `scripts/test_tree.py` preflight execution, and local/CI triggers.
     - **From-Scratch Tree Wizard:** Generates `AndroidProducts.mk`, `<prefix>_<codename>.mk`, `BoardConfig.mk`, `device.mk`, and `roomservice.xml`.
   - **Console:** Live SSE log streaming, ANSI cleanup, log search, `RamWatchdog` manual Pause/Resume/Cancel, and artifact list.
   - **Cloud:** Direct HTTPS GitHub Actions workflow listing, dispatch, run monitoring, exportable YAML templates, and Remote SSH x86_64 node testing.
   - **Lab:** Swapfile + zRAM planner (reviewable `sudo` scripts), toolchain preflight audit with exact `apt` command, and `RamWatchdog` RAM/thermal sliders.

2. **Ubuntu Chroot Engine (`engine/`)**: Pure Python 3.12 stdlib HTTP + SSE daemon on `127.0.0.1:8790` with `0600` Bearer token authentication (`~/.config/romforge/daemon.token`) and `RamWatchdog` (`SIGSTOP`/`SIGCONT` on ONLY the build job's process group).

## Quick Start

### 1. Run Engine Tests & Start Local Daemon (Ubuntu Chroot)
```bash
cd /home/ubuntu/logs/romforge/engine
python3 -m unittest discover -s tests -v
./romforge_ctl.sh start
./romforge_ctl.sh token
```

### 2. Build the Android APK
- **Via GitHub Actions (recommended if JDK/Android SDK isn't installed in chroot):** Push to GitHub and run `.github/workflows/build-apk.yml` to download `RomForge-Studio.apk`.
- **Locally (requires JDK 17 + Android SDK build-tools 35):**
  ```bash
  cd /home/ubuntu/logs/romforge/android-app
  ./gradlew testDebugUnitTest assembleDebug
  ```
