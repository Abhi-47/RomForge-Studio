import json
import os
import subprocess
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

from romforge.pipelines.kernel_builder import KernelBuildConfig, build_kernel_plan
from romforge.pipelines.recovery_builder import RecoveryBuildConfig, build_recovery_plan
from romforge.pipelines.rom_builder import RomBuildConfig, build_rom_plan
from romforge.ram_guard import RamWatchdog, WatchdogConfig
from romforge.server import create_server


class PipelinesAndServerTests(unittest.TestCase):
    def test_pipeline_plans(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ws = Path(tmp)
            kplan = build_kernel_plan(
                KernelBuildConfig(
                    codename="eqe",
                    defconfig="gki_defconfig vendor/kalama_GKI.config",
                    repo_url="https://github.com/example/kernel.git",
                    enable_ksu="kernelsu_next",
                    compiler_mode="llvm",
                    package_anykernel3=True,
                ),
                workspace_root=ws,
            )
            self.assertIn("KernelSU-Next", kplan["script"])
            self.assertIn("AnyKernel3", kplan["script"])
            self.assertIn("do.devicecheck=0", kplan["script"])
            self.assertIn("LLVM=1 LLVM_IAS=1 gki_defconfig vendor/kalama_GKI.config", kplan["script"])

            suki_plan = build_kernel_plan(
                KernelBuildConfig(codename="eqe", defconfig="gki_defconfig", enable_ksu="sukisu", compiler_mode="gcc_lld"),
                workspace_root=ws,
            )
            self.assertIn("SukiSU-Ultra", suki_plan["script"])
            self.assertIn("LD=ld.lld", suki_plan["script"])

            rplan = build_rom_plan(
                RomBuildConfig(codename="eqe", rom_flavor="lineage-22.1", execution_mode="cloud_github"),
                workspace_root=ws,
            )
            self.assertEqual(rplan["lunch_combo"], "lineage_eqe-userdebug")
            self.assertIn("repo init --depth=1", rplan["script"])
            self.assertIn("set +euo pipefail", rplan["script"])

            tree_dir = ws / "twrp_device_demo"
            (tree_dir / "scripts").mkdir(parents=True)
            (tree_dir / "BoardConfig.mk").write_text("TARGET_ARCH := arm64\n", encoding="utf-8")
            (tree_dir / "AndroidProducts.mk").write_text("PRODUCT_MAKEFILES := $(LOCAL_DIR)/twrp_eqe.mk\n", encoding="utf-8")
            (tree_dir / "twrp_eqe.mk").write_text("PRODUCT_DEVICE := eqe\nPRODUCT_NAME := twrp_eqe\n", encoding="utf-8")
            (tree_dir / "scripts" / "test_tree.py").write_text("print('tree ok')\n", encoding="utf-8")

            rec_plan = build_recovery_plan(
                RecoveryBuildConfig(device_tree_path=str(tree_dir), mode="preflight_only"),
                workspace_root=ws,
            )
            self.assertIn("test_tree.py", rec_plan["script"])

    def test_ram_watchdog_pause_and_resume(self) -> None:
        proc = subprocess.Popen(["sleep", "5"], start_new_session=True)
        pgid = os.getpgid(proc.pid)
        logs: list[str] = []
        states: list[str] = []
        mem_state = {"avail": 200, "temp": 55.0}

        def snap() -> dict[str, object]:
            return {
                "memory": {"mem_available_mb": mem_state["avail"], "swap_total_mb": 0, "swap_free_mb": 0},
                "thermals": {"soc_temp_c": mem_state["temp"]},
                "psi": {"memory": {"full_avg10": 0.0}},
            }

        wd = RamWatchdog(
            pgid=pgid,
            cfg=WatchdogConfig(min_avail_ram_mb=450, poll_interval_sec=0.1),
            on_log=logs.append,
            on_state_change=lambda st, _r: states.append(st),
            snapshot_fn=snap,
        )
        try:
            wd.evaluate_once()
            self.assertEqual(states[-1], "paused_ram")
            self.assertTrue(any("PAUSED" in line for line in logs))

            mem_state["avail"] = 1200
            wd.evaluate_once()
            self.assertEqual(states[-1], "running")
            self.assertTrue(any("RESUMED" in line for line in logs))
        finally:
            proc.kill()
            proc.wait(timeout=3)

    def test_http_server_auth_and_endpoints(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ws = Path(tmp) / "ws"
            jobs = Path(tmp) / "jobs"
            server, ctx = create_server(host="127.0.0.1", port=0, no_auth=False, workspaces_dir=ws, jobs_dir=jobs)
            port = server.server_address[1]
            t = threading.Thread(target=server.serve_forever, daemon=True)
            t.start()
            try:
                base = f"http://127.0.0.1:{port}"
                with urllib.request.urlopen(f"{base}/api/health", timeout=5) as resp:
                    health = json.loads(resp.read().decode())
                    self.assertEqual(health["status"], "ok")

                with self.assertRaises(urllib.error.HTTPError) as err:
                    urllib.request.urlopen(f"{base}/api/telemetry", timeout=5)
                self.assertEqual(err.exception.code, 401)

                bad_tail = urllib.request.Request(
                    f"{base}/api/jobs/nonexistent/logs?tail=notanint",
                    headers={"Authorization": f"Bearer {ctx.auth_token}"},
                )
                with self.assertRaises(urllib.error.HTTPError) as bad_err:
                    urllib.request.urlopen(bad_tail, timeout=5)
                self.assertEqual(bad_err.exception.code, 400)

                req = urllib.request.Request(
                    f"{base}/api/telemetry",
                    headers={"Authorization": f"Bearer {ctx.auth_token}"},
                )
                with urllib.request.urlopen(req, timeout=5) as resp:
                    telem = json.loads(resp.read().decode())
                    self.assertIn("memory", telem)

                cat_req = urllib.request.Request(
                    f"{base}/api/catalog",
                    headers={"Authorization": f"Bearer {ctx.auth_token}"},
                )
                with urllib.request.urlopen(cat_req, timeout=5) as resp:
                    cat = json.loads(resp.read().decode())
                    self.assertGreaterEqual(len(cat["roms"]), 10)
                    self.assertGreaterEqual(len(cat["recoveries"]), 6)

                cfg_dir = ws / "ksrc" / "arch" / "arm64" / "configs" / "vendor"
                cfg_dir.mkdir(parents=True)
                (cfg_dir / "crow_GKI.config").write_text("# test\n", encoding="utf-8")
                scan_req = urllib.request.Request(
                    f"{base}/api/builds/kernel/defconfigs",
                    data=json.dumps({"local_source_dir": str(ws / "ksrc")}).encode(),
                    headers={"Authorization": f"Bearer {ctx.auth_token}", "Content-Type": "application/json"},
                    method="POST",
                )
                with urllib.request.urlopen(scan_req, timeout=5) as resp:
                    scanned = json.loads(resp.read().decode())
                    self.assertIn("vendor/crow_GKI.config", scanned["defconfigs"])

                ktmpl_req = urllib.request.Request(
                    f"{base}/api/cloud/github/template",
                    data=json.dumps({"kind": "kernel", "codename": "eqe", "enable_ksu": "kernelsu_next"}).encode(),
                    headers={"Authorization": f"Bearer {ctx.auth_token}", "Content-Type": "application/json"},
                    method="POST",
                )
                with urllib.request.urlopen(ktmpl_req, timeout=5) as resp:
                    ktmpl = json.loads(resp.read().decode())
                    self.assertIn("AnyKernel3", ktmpl["yaml"])
                    self.assertIn("KernelSU-Next", ktmpl["yaml"])

                # Test real background job execution through JobManager
                job = ctx.jobs.start_script_job(
                    kind="test",
                    title="Echo smoke test",
                    script_text="#!/usr/bin/env bash\necho hello-romforge\necho '[ARTIFACT] /tmp/test.zip'\n",
                    cwd=str(ws),
                    watchdog_cfg=WatchdogConfig(enabled=False),
                )
                deadline = time.time() + 5.0
                while time.time() < deadline:
                    j = ctx.jobs.get_job(job.job_id)
                    if j and j.status == "completed":
                        break
                    time.sleep(0.05)
                done = ctx.jobs.get_job(job.job_id)
                self.assertIsNotNone(done)
                assert done is not None
                self.assertEqual(done.status, "completed")
                self.assertEqual(done.artifacts, ["/tmp/test.zip"])
                self.assertIn("hello-romforge", ctx.jobs.get_logs(job.job_id))
            finally:
                server.shutdown()
                server.server_close()


if __name__ == "__main__":
    unittest.main()
