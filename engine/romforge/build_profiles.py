"""8 GB RAM survival profiles, compiler/linker/JVM env tuning, and feasibility gates."""

from __future__ import annotations

from .config import ProfileId


def _safe_jobs(cpu_cores: int, mem_total_mb: int, swap_total_mb: int, target_kind: str, profile_id: ProfileId) -> int:
    effective_gb = (mem_total_mb + min(swap_total_mb, 24576) * 0.5) / 1024.0
    if profile_id == ProfileId.CLOUD_ONLY:
        return max(1, min(cpu_cores, 8))

    if target_kind == "kernel":
        cap = 4 if profile_id == ProfileId.BALANCED_8GB else 3
        if mem_total_mb <= 6144:
            cap = 2
        return max(1, min(cpu_cores, cap))

    if target_kind == "recovery":
        if effective_gb < 10.0 or profile_id == ProfileId.CONSERVATIVE_8GB:
            return 1
        return max(1, min(cpu_cores, 2))

    # Full ROM (AOSP / LineageOS / crDroid)
    if profile_id == ProfileId.EXTREME_AOSP_8GB and effective_gb >= 14.0:
        return 2
    return 1


def compute_build_env(
    profile_id: ProfileId,
    snapshot: dict[str, object],
    target_kind: str,
    ccache_dir: str = "",
    ccache_gb: int = 12,
    disable_thinlto: bool = True,
) -> dict[str, object]:
    """Build memory-constrained environment variables & flags tailored to an 8 GB device."""
    mem = dict(snapshot.get("memory", {}))  # type: ignore[arg-type]
    mem_total_mb = int(mem.get("mem_total_mb", 7168))
    swap_total_mb = int(mem.get("swap_total_mb", 0))
    cpu_cores = int(snapshot.get("cpu_cores", 4))

    jobs = _safe_jobs(cpu_cores, mem_total_mb, swap_total_mb, target_kind, profile_id)
    java_heap_mb = 1280 if profile_id == ProfileId.CONSERVATIVE_8GB else 1536
    if mem_total_mb <= 6144:
        java_heap_mb = 1024

    env: dict[str, str] = {
        "MALLOC_ARENA_MAX": "2",
        "LC_ALL": "C",
        "GIT_TERMINAL_PROMPT": "0",
        "NINJA_STATUS": "[%f/%t %e] ",
        "ROMFORGE_JOBS": str(jobs),
    }

    flags_summary: list[str] = [
        f"Parallel jobs capped at -j{jobs} (of {cpu_cores} cores)",
        "MALLOC_ARENA_MAX=2 (curbs glibc multi-thread arena RSS overhead)",
    ]

    if target_kind == "kernel":
        env["MAKEFLAGS"] = f"-j{jobs}"
        env["KCFLAGS"] = "-pipe"
        env["HOSTLDFLAGS"] = "-Wl,--no-keep-memory -Wl,--reduce-memory-overheads"
        if disable_thinlto:
            env["CONFIG_LTO_NONE"] = "y"
            flags_summary.append("LTO throttled/disabled to avoid multi-GB ld.lld spikes")
    else:
        env["NINJA_ARGS"] = f"-j{jobs}"
        env["SOONG_NUM_THREADS"] = str(jobs)
        env["ALLOW_MISSING_DEPENDENCIES"] = "true"
        env["_JAVA_OPTIONS"] = f"-Xmx{java_heap_mb}m -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
        env["JAVA_TOOL_OPTIONS"] = f"-Xmx{java_heap_mb}m -XX:+UseSerialGC"
        env["ANDROID_JACK_VM_ARGS"] = f"-Xmx{java_heap_mb}m -Dfile.encoding=UTF-8 -XX:+TieredCompilation"
        env["LDFLAGS"] = "-Wl,--no-keep-memory -Wl,--reduce-memory-overheads -Wl,--hash-size=31"
        flags_summary.append(f"JVM/Metalava/R8 heap capped at {java_heap_mb} MB with SerialGC")
        flags_summary.append("Linker configured with --no-keep-memory --reduce-memory-overheads")
        if disable_thinlto:
            env["USE_THINLTO_CACHE"] = "false"
            env["DISABLE_LTO"] = "true"
            flags_summary.append("ThinLTO disabled to keep ld.lld within 8 GB RAM + swap")

    if ccache_dir:
        env["USE_CCACHE"] = "1"
        env["CCACHE_EXEC"] = "ccache"
        env["CCACHE_DIR"] = ccache_dir
        env["CCACHE_MAXSIZE"] = f"{max(2, ccache_gb)}G"
        env["CCACHE_COMPRESS"] = "1"
        flags_summary.append(f"ccache enabled ({max(2, ccache_gb)} GB compressed)")

    return {
        "profile_id": profile_id.value,
        "target_kind": target_kind,
        "jobs": jobs,
        "java_heap_mb": java_heap_mb,
        "env": env,
        "notes": flags_summary,
    }


def assess_feasibility(
    target_kind: str,
    snapshot: dict[str, object],
    preflight: dict[str, object] | None = None,
    execution_mode: str = "local",
) -> dict[str, object]:
    """Return an honest hardware & toolchain feasibility report for the chosen build."""
    mem = dict(snapshot.get("memory", {}))  # type: ignore[arg-type]
    disk = dict(snapshot.get("disk", {}))  # type: ignore[arg-type]
    arch = str(snapshot.get("arch", "unknown"))

    mem_total_mb = int(mem.get("mem_total_mb", 0))
    swap_total_mb = int(mem.get("swap_total_mb", 0))
    free_gb = float(disk.get("free_gb", 0.0))

    requirements = {
        "kernel": {"min_swap_mb": 4096, "rec_swap_mb": 8192, "min_disk_gb": 12.0, "rec_disk_gb": 25.0},
        "recovery": {"min_swap_mb": 8192, "rec_swap_mb": 16384, "min_disk_gb": 45.0, "rec_disk_gb": 80.0},
        "rom": {"min_swap_mb": 16384, "rec_swap_mb": 24576, "min_disk_gb": 160.0, "rec_disk_gb": 250.0},
    }
    req = requirements.get(target_kind, requirements["rom"])

    warnings: list[str] = []
    blockers: list[str] = []

    if execution_mode in ("cloud_github", "remote_ssh"):
        return {
            "status": "READY_CLOUD",
            "can_proceed_local": True,
            "recommended_mode": execution_mode,
            "warnings": [],
            "blockers": [],
            "summary": "Cloud/Remote offload bypasses the 8 GB RAM, ARM64 x86_64-prebuilt, and local storage limits.",
        }

    if free_gb < req["min_disk_gb"]:
        blockers.append(
            f"Free disk is {free_gb:.1f} GB; {target_kind} needs at least {req['min_disk_gb']:.0f} GB "
            f"(recommended {req['rec_disk_gb']:.0f} GB)."
        )
    elif free_gb < req["rec_disk_gb"]:
        warnings.append(
            f"Free disk is {free_gb:.1f} GB (recommended {req['rec_disk_gb']:.0f} GB). Use shallow --depth=1 sync and prune .repo after sync."
        )

    if mem_total_mb < 9000 and swap_total_mb < req["min_swap_mb"]:
        msg = (
            f"Detected {mem_total_mb} MB RAM with {swap_total_mb} MB swap. "
            f"Recommended >= {req['min_swap_mb'] // 1024} GB swapfile before running local {target_kind} builds."
        )
        if target_kind == "kernel":
            warnings.append(msg)
        else:
            blockers.append(msg)

    if preflight:
        if target_kind == "kernel":
            missing_k = list(preflight.get("missing_kernel_packages", []))  # type: ignore[arg-type]
            if missing_k:
                blockers.append(
                    f"Missing kernel build packages ({len(missing_k)}): {', '.join(missing_k[:8])}"
                    + ("..." if len(missing_k) > 8 else "")
                    + ". Install via apt command below or switch to GitHub Actions."
                )
        else:
            missing_r = list(preflight.get("missing_rom_packages", []))  # type: ignore[arg-type]
            if missing_r:
                warnings.append(
                    f"Missing {target_kind} packages ({len(missing_r)}): {', '.join(missing_r[:8])}"
                    + ("..." if len(missing_r) > 8 else "")
                    + "."
                )

    if arch in ("aarch64", "arm64") and target_kind in ("recovery", "rom"):
        has_emu = False
        if preflight:
            tools = dict(preflight.get("tools", {}))  # type: ignore[arg-type]
            has_emu = bool(tools.get("box64") or tools.get("qemu-x86_64") or tools.get("qemu-x86_64-static"))
        emu_msg = (
            "Host is aarch64 while AOSP/TWRP prebuilts (clang, go, jdk, build-tools) default to linux-x86_64. "
            + ("Emulator detected (box64/qemu-x86_64), expect slower execution." if has_emu else
               "Neither box64 nor qemu-x86_64 is installed; local AOSP/TWRP requires ARM64 host prebuilt patches or x86_64 emulation, or GitHub Actions offload.")
        )
        if has_emu:
            warnings.append(emu_msg)
        else:
            blockers.append(emu_msg)

    if blockers:
        status = "CLOUD_RECOMMENDED" if target_kind in ("rom", "recovery") else "NEEDS_SETUP"
    elif warnings:
        status = "READY_WITH_WARNINGS"
    else:
        status = "READY"

    return {
        "status": status,
        "can_proceed_local": len(blockers) == 0,
        "recommended_mode": "cloud_github" if target_kind in ("rom", "recovery") and blockers else "local",
        "warnings": warnings,
        "blockers": blockers,
        "requirements": req,
        "summary": (
            "Ready for native local build." if status == "READY"
            else "Local build possible with warnings; monitor RamWatchdog closely." if status == "READY_WITH_WARNINGS"
            else "Local build blocked by swap/ARM64 prebuilt gaps — add swap + dependencies or switch to Cloud Offload."
        ),
    }
