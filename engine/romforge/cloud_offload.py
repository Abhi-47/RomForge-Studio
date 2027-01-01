"""GitHub Actions REST API offload client, workflow generator, and Remote SSH builder."""

from __future__ import annotations

import json
import shlex
import shutil
import subprocess
import urllib.error
import urllib.request
from pathlib import Path

GITHUB_API = "https://api.github.com"


class _StripAuthRedirectHandler(urllib.request.HTTPRedirectHandler):
    """Prevent forwarding GitHub Bearer tokens onto signed Azure/S3 artifact download URLs."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new_req = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new_req is not None and "api.github.com" not in newurl:
            new_req.headers.pop("Authorization", None)
            new_req.unredirected_hdrs.pop("Authorization", None)
        return new_req


_GITHUB_OPENER = urllib.request.build_opener(_StripAuthRedirectHandler())


def _github_request(method: str, path: str, token: str, payload: dict[str, object] | None = None) -> tuple[int, object]:
    url = path if path.startswith("https://") else f"{GITHUB_API}{path}"
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "RomForge-Studio/0.1",
    }
    if token.strip():
        headers["Authorization"] = f"Bearer {token.strip()}"
    body = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload).encode("utf-8")

    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with _GITHUB_OPENER.open(req, timeout=20) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, (json.loads(raw) if raw.strip() else {})
    except urllib.error.HTTPError as err:
        raw = err.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw)
        except json.JSONDecodeError:
            parsed = {"message": raw or str(err)}
        return err.code, parsed
    except (urllib.error.URLError, TimeoutError) as exc:
        return 0, {"message": str(exc)}


def list_workflows(owner_repo: str, token: str) -> dict[str, object]:
    code, data = _github_request("GET", f"/repos/{owner_repo}/actions/workflows", token)
    return {"ok": 200 <= code < 300, "status_code": code, "data": data}


def dispatch_workflow(
    owner_repo: str,
    workflow_id: str,
    ref: str,
    inputs: dict[str, str],
    token: str,
) -> dict[str, object]:
    code, data = _github_request(
        "POST",
        f"/repos/{owner_repo}/actions/workflows/{workflow_id}/dispatches",
        token,
        payload={"ref": ref, "inputs": inputs},
    )
    return {"ok": code in (201, 204), "status_code": code, "data": data}


def list_runs(owner_repo: str, token: str, per_page: int = 10) -> dict[str, object]:
    code, data = _github_request("GET", f"/repos/{owner_repo}/actions/runs?per_page={per_page}", token)
    return {"ok": 200 <= code < 300, "status_code": code, "data": data}


def get_run_jobs(owner_repo: str, run_id: int, token: str) -> dict[str, object]:
    code, data = _github_request("GET", f"/repos/{owner_repo}/actions/runs/{run_id}/jobs", token)
    return {"ok": 200 <= code < 300, "status_code": code, "data": data}


def list_artifacts(owner_repo: str, run_id: int, token: str) -> dict[str, object]:
    code, data = _github_request("GET", f"/repos/{owner_repo}/actions/runs/{run_id}/artifacts", token)
    return {"ok": 200 <= code < 300, "status_code": code, "data": data}


def render_custom_rom_workflow_yaml(
    codename: str,
    rom_manifest: str,
    rom_branch: str,
    lunch_target: str,
    make_target: str = "bacon",
) -> str:
    """Generate a disk-cleaned, swap-enabled GitHub Actions Custom ROM build workflow."""
    return f"""name: Build Custom ROM ({codename})

on:
  workflow_dispatch:
    inputs:
      codename:
        description: 'Device codename'
        required: true
        default: '{codename}'
      manifest_url:
        description: 'ROM manifest URL'
        required: true
        default: '{rom_manifest}'
      manifest_branch:
        description: 'ROM manifest branch'
        required: true
        default: '{rom_branch}'
      lunch_target:
        description: 'Lunch combo'
        required: true
        default: '{lunch_target}'
      make_target:
        description: 'Build target (bacon / otapackage / bootimage)'
        required: true
        default: '{make_target}'

permissions:
  contents: write

jobs:
  build-rom:
    runs-on: ubuntu-22.04
    timeout-minutes: 360
    steps:
      - name: Maximize runner disk space & configure 16G swap
        run: |
          sudo rm -rf /usr/share/dotnet /usr/local/lib/android /opt/ghc /opt/hostedtoolcache/CodeQL /usr/local/share/boost /usr/local/share/powershell /usr/local/graalvm /usr/local/.ghcup /usr/share/swift /opt/az
          sudo apt-get clean
          sudo fallocate -l 16G /swapfile || sudo dd if=/dev/zero of=/swapfile bs=1M count=16384 status=none
          sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
          df -h && free -h

      - name: Install Android build dependencies
        run: |
          sudo apt-get update
          sudo apt-get install -y --no-install-recommends bc bison build-essential ccache cpio curl flex g++-multilib gcc-multilib git git-lfs gnupg gperf imagemagick lib32ncurses5-dev lib32readline-dev lib32z1-dev libelf-dev liblz4-tool libncurses5 libncurses5-dev libsdl1.2-dev libssl-dev libxml2 libxml2-utils lz4 lzop pngcrush python3 rsync schedtool squashfs-tools xsltproc zip zlib1g-dev
          mkdir -p "$HOME/.local/bin"
          curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o "$HOME/.local/bin/repo"
          chmod +x "$HOME/.local/bin/repo"
          echo "$HOME/.local/bin" >> "$GITHUB_PATH"

      - name: Checkout local manifests / device repository
        uses: actions/checkout@v4
        with:
          path: local_repo

      - name: Sync ROM source (shallow)
        run: |
          mkdir -p "$RUNNER_TEMP/rom/.repo/local_manifests"
          cd "$RUNNER_TEMP/rom"
          repo init --depth=1 -u "${{{{ inputs.manifest_url }}}}" -b "${{{{ inputs.manifest_branch }}}}" --git-lfs --no-clone-bundle
          if [ -f "$GITHUB_WORKSPACE/local_repo/roomservice.xml" ]; then
            cp "$GITHUB_WORKSPACE/local_repo/roomservice.xml" .repo/local_manifests/roomservice.xml
          fi
          repo sync -c --force-sync --no-tags --no-clone-bundle -j"$(nproc)"
          rm -rf .repo/project-objects

      - name: Compile Custom ROM
        run: |
          cd "$RUNNER_TEMP/rom"
          export USE_CCACHE=1
          export CCACHE_EXEC=/usr/bin/ccache
          ccache -M 25G
          set +u
          source build/envsetup.sh
          lunch "${{{{ inputs.lunch_target }}}}"
          set -u
          mka "${{{{ inputs.make_target }}}}"

      - name: Collect & upload ROM artifacts
        uses: actions/upload-artifact@v4
        with:
          name: RomForge-${{{{ inputs.codename }}}}
          path: |
            ${{{{ runner.temp }}}}/rom/out/target/product/${{{{ inputs.codename }}}}/*.zip
            ${{{{ runner.temp }}}}/rom/out/target/product/${{{{ inputs.codename }}}}/boot.img
            ${{{{ runner.temp }}}}/rom/out/target/product/${{{{ inputs.codename }}}}/vendor_boot.img
"""


def render_kernel_workflow_yaml(
    codename: str,
    kernel_repo: str,
    kernel_branch: str,
    defconfig: str,
    enable_ksu: str = "kernelsu_next",
) -> str:
    """Generate a ready-to-run GitHub Actions Kernel + KernelSU + AnyKernel3 workflow."""
    return f"""name: Build Kernel ({codename})

on:
  workflow_dispatch:
    inputs:
      codename:
        required: true
        default: '{codename}'
      kernel_repo:
        required: true
        default: '{kernel_repo}'
      kernel_branch:
        required: true
        default: '{kernel_branch}'
      defconfig:
        required: true
        default: '{defconfig}'
      enable_ksu:
        required: true
        default: '{enable_ksu}'

jobs:
  build-kernel:
    runs-on: ubuntu-24.04
    steps:
      - name: Install Clang/LLVM kernel build deps
        run: |
          sudo apt-get update
          sudo apt-get install -y --no-install-recommends bc bison build-essential clang cpio flex git libelf-dev libssl-dev lld llvm lz4 python3 zip zlib1g-dev

      - name: Clone kernel & integrate KernelSU
        run: |
          git clone --depth=1 -b "${{{{ inputs.kernel_branch }}}}" "${{{{ inputs.kernel_repo }}}}" kernel_src
          cd kernel_src
          if [ "${{{{ inputs.enable_ksu }}}}" = "kernelsu" ]; then
            curl -LSs https://raw.githubusercontent.com/tiann/KernelSU/main/kernel/setup.sh | bash -s -
          elif [ "${{{{ inputs.enable_ksu }}}}" = "kernelsu_next" ]; then
            curl -LSs https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next/next/kernel/setup.sh | bash -s -
          elif [ "${{{{ inputs.enable_ksu }}}}" = "sukisu" ]; then
            curl -LSs https://raw.githubusercontent.com/SukiSU-Ultra/SukiSU-Ultra/main/kernel/setup.sh | bash -s -
          fi

      - name: Compile Kernel + AnyKernel3 ZIP
        run: |
          cd kernel_src
          make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 "${{{{ inputs.defconfig }}}}"
          if [ "${{{{ inputs.enable_ksu }}}}" != "none" ] && [ -x scripts/config ]; then
            scripts/config --file out/.config -e KSU -e KPROBES -e HAVE_KPROBES -e KPROBE_EVENTS || true
            make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 olddefconfig
          fi
          make O=out ARCH=arm64 LLVM=1 LLVM_IAS=1 -j"$(nproc)"
          git clone --depth=1 https://github.com/osm0sis/AnyKernel3.git ../ak3
          sed -i "s/^do.devicecheck=.*/do.devicecheck=0/" ../ak3/anykernel.sh || true
          sed -i "s|^BLOCK=.*|BLOCK=auto;|" ../ak3/anykernel.sh || true
          sed -i "s|^IS_SLOT_DEVICE=.*|IS_SLOT_DEVICE=auto;|" ../ak3/anykernel.sh || true
          cp out/arch/arm64/boot/Image* ../ak3/
          [ -f out/arch/arm64/boot/dtbo.img ] && cp out/arch/arm64/boot/dtbo.img ../ak3/ || true
          mkdir -p ../dist
          (cd ../ak3 && zip -r9 "../dist/RomForge-Kernel-${{{{ inputs.codename }}}}.zip" . -x ".git/*" "README.md" "*placeholder")

      - uses: actions/upload-artifact@v4
        with:
          name: RomForge-Kernel-${{{{ inputs.codename }}}}
          path: dist/*.zip
"""


def test_ssh_connection(host: str, user: str, port: int = 22) -> dict[str, object]:
    ssh_bin = shutil.which("ssh")
    if not ssh_bin:
        return {"ok": False, "error": "openssh-client (ssh) is not installed in chroot"}
    target = f"{user}@{host}" if user.strip() else host
    cmd = [
        ssh_bin,
        "-p", str(int(port)),
        "-o", "BatchMode=yes",
        "-o", "ConnectTimeout=8",
        "-o", "StrictHostKeyChecking=accept-new",
        target,
        "uname -a && free -m && nproc && df -h .",
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=12)
        return {
            "ok": proc.returncode == 0,
            "stdout": proc.stdout.strip(),
            "stderr": proc.stderr.strip(),
            "command": " ".join(shlex.quote(c) for c in cmd),
        }
    except (subprocess.SubprocessError, OSError) as exc:
        return {"ok": False, "error": str(exc)}


def build_ssh_offload_script(host: str, user: str, port: int, remote_dir: str, remote_script: str) -> str:
    """Wrap a remote build script for streaming over SSH via JobManager."""
    target = f"{user}@{host}" if user.strip() else host
    escaped_dir = shlex.quote(remote_dir)
    return "\n".join([
        "#!/usr/bin/env bash",
        "set -euo pipefail",
        f'echo "[STAGE] Connecting to remote x86_64 builder {target}:{port}..."',
        f"ssh -p {int(port)} -o BatchMode=yes -o ServerAliveInterval=30 {shlex.quote(target)} bash -s << 'REMOTE_BUILD_EOF'",
        "set -euo pipefail",
        f"mkdir -p {escaped_dir} && cd {escaped_dir}",
        remote_script,
        "REMOTE_BUILD_EOF",
        "",
    ])
