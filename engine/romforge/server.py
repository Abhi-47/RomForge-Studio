"""Local HTTP JSON + SSE server bridging Android APK and Ubuntu chroot build engine."""

from __future__ import annotations

import argparse
import hmac
import json
import os
import queue
import signal
import sys
import threading
from functools import partial
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

from . import __version__
from .build_profiles import assess_feasibility, compute_build_env
from .catalog import get_full_catalog, scan_kernel_defconfigs
from .cloud_offload import (
    build_ssh_offload_script,
    dispatch_workflow,
    get_run_jobs,
    list_artifacts,
    list_runs,
    list_workflows,
    render_custom_rom_workflow_yaml,
    render_kernel_workflow_yaml,
    test_ssh_connection,
)
from .config import (
    DEFAULT_HOST,
    DEFAULT_PORT,
    ProfileId,
    ensure_auth_token,
    get_workspaces_dir,
)
from .device_probe import (
    discover_device_trees,
    inspect_local_tree,
    probe_adb_devices,
    probe_device_props_adb,
)
from .job_manager import JobManager
from .pipelines.kernel_builder import KernelBuildConfig, build_kernel_plan
from .pipelines.recovery_builder import RecoveryBuildConfig, build_recovery_plan
from .pipelines.rom_builder import RomBuildConfig, build_rom_plan
from .preflight import audit_environment, build_install_script
from .ram_guard import WatchdogConfig
from .swap_planner import analyze_swap_need, generate_swap_script
from .telemetry import collect_snapshot
from .tree_generator import DeviceSpec, generate_rom_tree_bundle


class EngineContext:
    def __init__(self, auth_token: str | None, workspaces_dir: Path, jobs_dir: Path | None = None) -> None:
        self.auth_token = auth_token
        self.workspaces_dir = workspaces_dir
        self.workspaces_dir.mkdir(parents=True, exist_ok=True)
        self.jobs = JobManager(jobs_dir=jobs_dir)


def _parse_profile(raw: str | None, default: ProfileId = ProfileId.CONSERVATIVE_8GB) -> ProfileId:
    if not raw:
        return default
    try:
        return ProfileId(raw)
    except ValueError:
        return default


def _parse_watchdog(body: dict[str, Any]) -> WatchdogConfig:
    return WatchdogConfig(
        min_avail_ram_mb=int(body.get("min_avail_ram_mb", 450)),
        min_swap_free_mb=int(body.get("min_swap_free_mb", 512)),
        thermal_pause_c=float(body.get("thermal_pause_c", 82.0)),
        thermal_resume_c=float(body.get("thermal_resume_c", 68.0)),
        enabled=bool(body.get("watchdog_enabled", True)),
    )


class RomForgeHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def __init__(self, *args: Any, ctx: EngineContext, **kwargs: Any) -> None:
        self.ctx = ctx
        super().__init__(*args, **kwargs)

    def log_message(self, format: str, *args: Any) -> None:
        # Keep daemon stdout clean; write concise request trace only when debug enabled.
        if os.environ.get("ROMFORGE_HTTP_LOG") == "1":
            sys.stderr.write("[http] " + (format % args) + "\n")

    def _send_json(self, status: int, payload: object) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def _read_json(self) -> dict[str, Any]:
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0:
            return {}
        if length > 2 * 1024 * 1024:
            raise ValueError("Payload too large")
        raw = self.rfile.read(length).decode("utf-8")
        parsed = json.loads(raw)
        if not isinstance(parsed, dict):
            raise ValueError("JSON body must be an object")
        return parsed

    def _authorized(self) -> bool:
        expected = self.ctx.auth_token
        if not expected:
            return True
        header = self.headers.get("Authorization", "")
        if not header.startswith("Bearer "):
            return False
        token = header[len("Bearer "):].strip()
        return hmac.compare_digest(token, expected)

    def _require_auth(self) -> bool:
        if self._authorized():
            return True
        self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Missing or invalid Bearer token"})
        return False

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path
        qs = parse_qs(parsed.query)

        if path == "/api/health":
            snap = collect_snapshot(self.ctx.workspaces_dir)
            mem = dict(snap["memory"])  # type: ignore[arg-type]
            self._send_json(HTTPStatus.OK, {
                "status": "ok",
                "version": __version__,
                "arch": snap["arch"],
                "mem_total_mb": mem.get("mem_total_mb", 0),
                "swap_total_mb": mem.get("swap_total_mb", 0),
                "auth_required": bool(self.ctx.auth_token),
            })
            return

        if not self._require_auth():
            return

        if path == "/api/telemetry":
            self._send_json(HTTPStatus.OK, collect_snapshot(self.ctx.workspaces_dir))
            return

        if path == "/api/preflight":
            self._send_json(HTTPStatus.OK, audit_environment(self.ctx.workspaces_dir))
            return

        if path == "/api/catalog":
            self._send_json(HTTPStatus.OK, get_full_catalog(discover_device_trees()))
            return

        if path == "/api/trees/discover":
            self._send_json(HTTPStatus.OK, {"trees": discover_device_trees()})
            return

        if path == "/api/adb/devices":
            self._send_json(HTTPStatus.OK, probe_adb_devices())
            return

        if path == "/api/adb/props":
            serial = qs.get("serial", [None])[0]
            self._send_json(HTTPStatus.OK, probe_device_props_adb(serial))
            return

        if path == "/api/jobs":
            self._send_json(HTTPStatus.OK, {"jobs": self.ctx.jobs.list_jobs()})
            return

        if path.startswith("/api/jobs/"):
            parts = path.strip("/").split("/")
            if len(parts) == 3:
                job = self.ctx.jobs.get_job(parts[2])
                if not job:
                    self._send_json(HTTPStatus.NOT_FOUND, {"error": "Job not found"})
                    return
                self._send_json(HTTPStatus.OK, job.to_dict())
                return
            if len(parts) == 4 and parts[3] == "logs":
                try:
                    tail = int(qs.get("tail", ["400"])[0])
                except ValueError:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Invalid tail query parameter"})
                    return
                job = self.ctx.jobs.get_job(parts[2])
                if not job:
                    self._send_json(HTTPStatus.NOT_FOUND, {"error": "Job not found"})
                    return
                self._send_json(HTTPStatus.OK, {
                    "job": job.to_dict(),
                    "lines": self.ctx.jobs.get_logs(parts[2], tail=tail),
                })
                return
            if len(parts) == 4 and parts[3] == "stream":
                try:
                    tail = int(qs.get("tail", ["400"])[0])
                except ValueError:
                    tail = 400
                self._handle_sse(parts[2], tail=tail)
                return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": f"Unknown endpoint: {path}"})

    def _handle_sse(self, job_id: str, tail: int = 400) -> None:
        sub = self.ctx.jobs.subscribe(job_id, tail=tail)
        if sub is None:
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Job not found"})
            return
        snapshot_lines, q = sub
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()
        try:
            for line in snapshot_lines:
                msg = f"data: {json.dumps({'line': line})}\n\n".encode("utf-8")
                self.wfile.write(msg)
            self.wfile.flush()
            while True:
                try:
                    item = q.get(timeout=5.0)
                    if item is None:
                        job = self.ctx.jobs.get_job(job_id)
                        done_payload = json.dumps({"done": True, "job": job.to_dict() if job else {}})
                        self.wfile.write(f"event: done\ndata: {done_payload}\n\n".encode("utf-8"))
                        self.wfile.flush()
                        break
                    self.wfile.write(f"data: {json.dumps({'line': item})}\n\n".encode("utf-8"))
                    self.wfile.flush()
                except queue.Empty:
                    self.wfile.write(b": ping\n\n")
                    self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        finally:
            self.ctx.jobs.unsubscribe(job_id, q)

    def do_POST(self) -> None:
        if not self._require_auth():
            return
        parsed = urlparse(self.path)
        path = parsed.path

        try:
            body = self._read_json()
        except (ValueError, json.JSONDecodeError) as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": f"Invalid JSON body: {exc}"})
            return

        try:
            self._dispatch_post(path, body)
        except (KeyError, TypeError, ValueError) as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": str(exc)})

    def _dispatch_post(self, path: str, body: dict[str, Any]) -> None:
        if path == "/api/preflight/install":
            target_kind = str(body.get("target_kind", "kernel"))
            plan = build_install_script(target_kind, self.ctx.workspaces_dir)
            if not plan["needed"]:
                self._send_json(HTTPStatus.OK, {"already_installed": True, "message": "All required modules are already installed."})
                return
            job = self.ctx.jobs.start_script_job(
                kind="setup",
                title=f"Install {target_kind} modules",
                script_text=str(plan["script"]),
                cwd=str(self.ctx.workspaces_dir),
                watchdog_cfg=WatchdogConfig(enabled=False),
            )
            self._send_json(HTTPStatus.CREATED, {"already_installed": False, "job": job.to_dict(), "packages": plan["packages"]})
            return

        if path == "/api/swap/plan":
            target_kind = str(body.get("target_kind", "recovery"))
            swap_path = str(body.get("swap_path", "/swapfile.romforge"))
            snap = collect_snapshot(self.ctx.workspaces_dir)
            analysis = analyze_swap_need(target_kind, snap)
            size_gb = int(body.get("size_gb") or analysis["recommended_total_swap_gb"] or 8)
            scripts = generate_swap_script(
                swap_path=swap_path,
                size_gb=size_gb,
                swappiness=int(body.get("swappiness", 100)),
            )
            self._send_json(HTTPStatus.OK, {"analysis": analysis, "scripts": scripts})
            return

        if path == "/api/profile/preview":
            profile_id = _parse_profile(body.get("profile_id"))
            target_kind = str(body.get("target_kind", "rom"))
            execution_mode = str(body.get("execution_mode", "local"))
            audit = audit_environment(self.ctx.workspaces_dir)
            snap = dict(audit["snapshot"])  # type: ignore[arg-type]
            env_info = compute_build_env(
                profile_id=profile_id,
                snapshot=snap,
                target_kind=target_kind,
                ccache_dir=str(self.ctx.workspaces_dir / "ccache"),
                ccache_gb=int(body.get("ccache_gb", 12)),
                disable_thinlto=bool(body.get("disable_thinlto", True)),
            )
            feasibility = assess_feasibility(target_kind, snap, audit, execution_mode=execution_mode)
            self._send_json(HTTPStatus.OK, {"profile": env_info, "feasibility": feasibility})
            return

        if path == "/api/trees/inspect":
            tree_path = str(body["path"])
            self._send_json(HTTPStatus.OK, inspect_local_tree(tree_path))
            return

        if path == "/api/trees/generate":
            spec = DeviceSpec(
                codename=str(body["codename"]),
                brand=str(body.get("brand", "motorola")),
                manufacturer=str(body.get("manufacturer", body.get("brand", "motorola"))),
                model=str(body.get("model", "Custom Device")),
                platform=str(body.get("platform", "taro")),
                rom_prefix=str(body.get("rom_prefix", "lineage")),
                branch=str(body.get("branch", "lineage-22.1")),
                ab_partitions=bool(body.get("ab_partitions", True)),
                virtual_ab=bool(body.get("virtual_ab", True)),
                dynamic_partitions=bool(body.get("dynamic_partitions", True)),
                boot_header_version=int(body.get("boot_header_version", 4)),
                page_size=int(body.get("page_size", 4096)),
                shipping_api_level=int(body.get("shipping_api_level", 34)),
                device_repo=str(body.get("device_repo", "")),
                kernel_repo=str(body.get("kernel_repo", "")),
                vendor_repo=str(body.get("vendor_repo", "")),
                device_branch=str(body.get("device_branch", "")),
                kernel_branch=str(body.get("kernel_branch", "")),
                vendor_branch=str(body.get("vendor_branch", "")),
            )
            write_to_workspace = bool(body.get("write_to_workspace", False))
            out_dir = (
                self.ctx.workspaces_dir / "generated-trees" / f"{spec.brand}_{spec.codename}"
                if write_to_workspace else None
            )
            result = generate_rom_tree_bundle(spec, output_dir=out_dir)
            self._send_json(HTTPStatus.OK, result)
            return

        if path == "/api/builds/kernel/defconfigs":
            src = str(body.get("local_source_dir", ""))
            arch = str(body.get("arch", "arm64"))
            self._send_json(HTTPStatus.OK, {"defconfigs": scan_kernel_defconfigs(src, arch=arch)})
            return

        if path in ("/api/builds/kernel/plan", "/api/builds/kernel/start"):
            cfg = KernelBuildConfig(
                codename=str(body.get("codename", "eqe")),
                defconfig=str(body["defconfig"]),
                repo_url=str(body.get("repo_url", "")),
                branch=str(body.get("branch", "main")),
                local_source_dir=str(body.get("local_source_dir", "")),
                arch=str(body.get("arch", "arm64")),
                use_llvm=bool(body.get("use_llvm", True)),
                compiler_mode=str(body.get("compiler_mode", "llvm")),
                enable_ksu=str(body.get("enable_ksu", "none")),
                package_anykernel3=bool(body.get("package_anykernel3", True)),
                shallow_clone=bool(body.get("shallow_clone", True)),
                disable_thinlto=bool(body.get("disable_thinlto", True)),
                ccache_gb=int(body.get("ccache_gb", 8)),
                profile_id=_parse_profile(body.get("profile_id")),
            )
            plan = build_kernel_plan(cfg, workspace_root=self.ctx.workspaces_dir)
            if path.endswith("/plan"):
                self._send_json(HTTPStatus.OK, plan)
                return
            if not bool(dict(plan["feasibility"]).get("can_proceed_local")) and not bool(body.get("force_local", False)):  # type: ignore[arg-type]
                self._send_json(HTTPStatus.CONFLICT, {
                    "error": "Kernel local preflight has blockers (install missing clang/lld/headers in Lab or switch to GitHub Actions).",
                    "plan": plan,
                })
                return
            job = self.ctx.jobs.start_script_job(
                kind="kernel",
                title=f"Kernel {cfg.codename} ({cfg.defconfig})",
                script_text=str(plan["script"]),
                cwd=str(plan["work_dir"]),
                env_overrides=dict(plan["env"]),  # type: ignore[arg-type]
                watchdog_cfg=_parse_watchdog(body),
            )
            self._send_json(HTTPStatus.CREATED, {"job": job.to_dict(), "plan": plan})
            return

        if path in ("/api/builds/recovery/plan", "/api/builds/recovery/start"):
            cfg = RecoveryBuildConfig(
                device_tree_path=str(body["device_tree_path"]),
                codename=str(body.get("codename", "")),
                brand=str(body.get("brand", "motorola")),
                flavor=str(body.get("flavor", "twrp-14.1")),
                mode=str(body.get("mode", "preflight_only")),
                shallow_sync=bool(body.get("shallow_sync", True)),
                profile_id=_parse_profile(body.get("profile_id")),
            )
            plan = build_recovery_plan(cfg, workspace_root=self.ctx.workspaces_dir)
            if path.endswith("/plan"):
                self._send_json(HTTPStatus.OK, plan)
                return
            job = self.ctx.jobs.start_script_job(
                kind="recovery",
                title=f"Recovery {plan['codename']} ({cfg.mode})",
                script_text=str(plan["script"]),
                cwd=str(plan["work_dir"]),
                env_overrides=dict(plan["env"]),  # type: ignore[arg-type]
                watchdog_cfg=_parse_watchdog(body),
            )
            self._send_json(HTTPStatus.CREATED, {"job": job.to_dict(), "plan": plan})
            return

        if path in ("/api/builds/rom/plan", "/api/builds/rom/start"):
            cfg = RomBuildConfig(
                codename=str(body.get("codename", "eqe")),
                rom_flavor=str(body.get("rom_flavor", "lineage-22.1")),
                manifest_url=str(body.get("manifest_url", "")),
                branch=str(body.get("branch", "")),
                lunch_prefix=str(body.get("lunch_prefix", "")),
                build_variant=str(body.get("build_variant", "userdebug")),
                target=str(body.get("target", "bacon")),
                roomservice_xml=str(body.get("roomservice_xml", "")),
                execution_mode=str(body.get("execution_mode", "cloud_github")),
                shallow_sync=bool(body.get("shallow_sync", True)),
                prune_repo_after_sync=bool(body.get("prune_repo_after_sync", True)),
                staged_compile=bool(body.get("staged_compile", True)),
                disable_thinlto=bool(body.get("disable_thinlto", True)),
                ccache_gb=int(body.get("ccache_gb", 20)),
                profile_id=_parse_profile(body.get("profile_id"), ProfileId.EXTREME_AOSP_8GB),
            )
            plan = build_rom_plan(cfg, workspace_root=self.ctx.workspaces_dir)
            if path.endswith("/plan"):
                self._send_json(HTTPStatus.OK, plan)
                return
            if cfg.execution_mode == "local_8gb_extreme" and not bool(dict(plan["feasibility"]).get("can_proceed_local")) and not bool(body.get("force_local", False)):  # type: ignore[arg-type]
                self._send_json(HTTPStatus.CONFLICT, {
                    "error": "Local 8GB feasibility gate has blockers. Pass force_local=true to override or use Cloud Offload.",
                    "plan": plan,
                })
                return
            job = self.ctx.jobs.start_script_job(
                kind="rom",
                title=f"ROM {cfg.rom_flavor} ({plan['codename']})",
                script_text=str(plan["script"]),
                cwd=str(plan["work_dir"]),
                env_overrides=dict(plan["env"]),  # type: ignore[arg-type]
                watchdog_cfg=_parse_watchdog(body),
            )
            self._send_json(HTTPStatus.CREATED, {"job": job.to_dict(), "plan": plan})
            return

        if path.startswith("/api/jobs/"):
            parts = path.strip("/").split("/")
            if len(parts) == 4:
                job_id, action = parts[2], parts[3]
                if action == "pause":
                    ok, msg = self.ctx.jobs.pause_job(job_id)
                elif action == "resume":
                    ok, msg = self.ctx.jobs.resume_job(job_id)
                elif action == "cancel":
                    ok, msg = self.ctx.jobs.cancel_job(job_id)
                else:
                    self._send_json(HTTPStatus.NOT_FOUND, {"error": f"Unknown job action: {action}"})
                    return
                self._send_json(HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST, {"ok": ok, "message": msg})
                return

        if path == "/api/cloud/github/workflows":
            self._send_json(HTTPStatus.OK, list_workflows(str(body["owner_repo"]), str(body.get("token", ""))))
            return

        if path == "/api/cloud/github/dispatch":
            inputs = {str(k): str(v) for k, v in dict(body.get("inputs", {})).items()}
            res = dispatch_workflow(
                owner_repo=str(body["owner_repo"]),
                workflow_id=str(body["workflow_id"]),
                ref=str(body.get("ref", "main")),
                inputs=inputs,
                token=str(body["token"]),
            )
            self._send_json(HTTPStatus.OK if res["ok"] else HTTPStatus.BAD_GATEWAY, res)
            return

        if path == "/api/cloud/github/runs":
            self._send_json(HTTPStatus.OK, list_runs(str(body["owner_repo"]), str(body.get("token", ""))))
            return

        if path == "/api/cloud/github/run-jobs":
            self._send_json(HTTPStatus.OK, get_run_jobs(str(body["owner_repo"]), int(body["run_id"]), str(body.get("token", ""))))
            return

        if path == "/api/cloud/github/artifacts":
            self._send_json(HTTPStatus.OK, list_artifacts(str(body["owner_repo"]), int(body["run_id"]), str(body.get("token", ""))))
            return

        if path == "/api/cloud/github/template":
            kind = str(body.get("kind", "rom"))
            codename = str(body.get("codename", "eqe"))
            if kind == "kernel":
                yaml_text = render_kernel_workflow_yaml(
                    codename=codename,
                    kernel_repo=str(body.get("kernel_repo", "https://android.googlesource.com/kernel/common")),
                    kernel_branch=str(body.get("kernel_branch", "android14-6.1")),
                    defconfig=str(body.get("defconfig", "gki_defconfig")),
                    enable_ksu=str(body.get("enable_ksu", "kernelsu_next")),
                )
                self._send_json(HTTPStatus.OK, {"filename": f"build-kernel-{codename}.yml", "yaml": yaml_text})
                return
            yaml_text = render_custom_rom_workflow_yaml(
                codename=codename,
                rom_manifest=str(body.get("manifest_url", "https://github.com/LineageOS/android.git")),
                rom_branch=str(body.get("branch", "lineage-22.1")),
                lunch_target=str(body.get("lunch_target", "lineage_eqe-userdebug")),
                make_target=str(body.get("make_target", "bacon")),
            )
            self._send_json(HTTPStatus.OK, {"filename": f"build-rom-{codename}.yml", "yaml": yaml_text})
            return

        if path == "/api/cloud/ssh/test":
            res = test_ssh_connection(
                host=str(body["host"]),
                user=str(body.get("user", "ubuntu")),
                port=int(body.get("port", 22)),
            )
            self._send_json(HTTPStatus.OK, res)
            return

        if path == "/api/cloud/ssh/start":
            remote_script = str(body["script"])
            wrapped = build_ssh_offload_script(
                host=str(body["host"]),
                user=str(body.get("user", "ubuntu")),
                port=int(body.get("port", 22)),
                remote_dir=str(body.get("remote_dir", "~/romforge-remote")),
                remote_script=remote_script,
            )
            job = self.ctx.jobs.start_script_job(
                kind="remote_ssh",
                title=f"Remote SSH ({body['host']})",
                script_text=wrapped,
                cwd=str(self.ctx.workspaces_dir),
                watchdog_cfg=WatchdogConfig(enabled=False),
            )
            self._send_json(HTTPStatus.CREATED, {"job": job.to_dict()})
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": f"Unknown endpoint: {path}"})


def create_server(
    host: str = DEFAULT_HOST,
    port: int = DEFAULT_PORT,
    no_auth: bool = False,
    workspaces_dir: Path | None = None,
    jobs_dir: Path | None = None,
) -> tuple[ThreadingHTTPServer, EngineContext]:
    token = None if no_auth else ensure_auth_token()
    ctx = EngineContext(
        auth_token=token,
        workspaces_dir=workspaces_dir or get_workspaces_dir(),
        jobs_dir=jobs_dir,
    )
    handler_cls = partial(RomForgeHandler, ctx=ctx)
    ThreadingHTTPServer.allow_reuse_address = True
    server = ThreadingHTTPServer((host, port), handler_cls)
    return server, ctx


def main() -> int:
    parser = argparse.ArgumentParser(description="RomForge Studio local build engine daemon")
    parser.add_argument("--host", default=DEFAULT_HOST)
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--no-auth", action="store_true", help="Disable Bearer token check (testing only)")
    parser.add_argument("--print-token", action="store_true", help="Print token path on startup")
    args = parser.parse_args()

    server, ctx = create_server(host=args.host, port=args.port, no_auth=args.no_auth)

    def _shutdown(_signum: int, _frame: Any) -> None:
        # Must not call server.shutdown() synchronously on the thread running serve_forever().
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, _shutdown)
    signal.signal(signal.SIGINT, _shutdown)

    print(f"RomForge engine listening on http://{args.host}:{args.port} (workspaces={ctx.workspaces_dir})", flush=True)
    if ctx.auth_token and args.print_token:
        print(f"Bearer token: {ctx.auth_token}", flush=True)
    try:
        server.serve_forever()
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
