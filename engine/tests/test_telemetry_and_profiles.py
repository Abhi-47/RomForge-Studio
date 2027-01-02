import tempfile
import unittest
from pathlib import Path

from romforge.build_profiles import assess_feasibility, compute_build_env
from romforge.config import ProfileId
from romforge.swap_planner import analyze_swap_need, generate_swap_script
from romforge.telemetry import (
    collect_snapshot,
    parse_meminfo_text,
    parse_psi_file,
    parse_swaps_text,
)


class TelemetryAndProfileTests(unittest.TestCase):
    def test_parse_meminfo_and_swaps_and_psi(self) -> None:
        meminfo = "\n".join([
            "MemTotal:        7340032 kB",
            "MemFree:          524288 kB",
            "MemAvailable:    2097152 kB",
            "Buffers:          131072 kB",
            "Cached:          1048576 kB",
            "SwapTotal:      16777216 kB",
            "SwapFree:       14680064 kB",
        ])
        parsed = parse_meminfo_text(meminfo)
        self.assertEqual(parsed["mem_total_mb"], 7168)
        self.assertEqual(parsed["mem_available_mb"], 2048)
        self.assertEqual(parsed["mem_used_mb"], 5120)
        self.assertEqual(parsed["swap_total_mb"], 16384)
        self.assertEqual(parsed["swap_used_mb"], 2048)

        swaps = parse_swaps_text(
            "Filename\tType\tSize\tUsed\tPriority\n/swapfile\tfile\t8388608\t1048576\t10\n"
        )
        self.assertEqual(len(swaps), 1)
        self.assertEqual(swaps[0]["size_mb"], 8192)
        self.assertEqual(swaps[0]["used_mb"], 1024)

        psi = parse_psi_file(
            "some avg10=12.50 avg60=5.10 avg300=1.00 total=1000\n"
            "full avg10=4.25 avg60=1.50 avg300=0.40 total=400\n"
        )
        self.assertEqual(psi["some_avg10"], 12.5)
        self.assertEqual(psi["full_avg10"], 4.25)

    def test_8gb_build_env_throttling(self) -> None:
        snap = {
            "cpu_cores": 7,
            "arch": "aarch64",
            "memory": {"mem_total_mb": 7168, "swap_total_mb": 0},
            "disk": {"free_gb": 170.0},
        }
        rom_env = compute_build_env(ProfileId.EXTREME_AOSP_8GB, snap, "rom", ccache_dir="/tmp/cc", ccache_gb=12)
        self.assertEqual(rom_env["jobs"], 1)
        self.assertEqual(rom_env["env"]["MALLOC_ARENA_MAX"], "2")
        self.assertIn("-XX:+UseSerialGC", rom_env["env"]["_JAVA_OPTIONS"])
        self.assertEqual(rom_env["env"]["DISABLE_LTO"], "true")
        self.assertEqual(rom_env["env"]["CCACHE_MAXSIZE"], "12G")

        kern_env = compute_build_env(ProfileId.CONSERVATIVE_8GB, snap, "kernel")
        self.assertEqual(kern_env["jobs"], 3)
        self.assertEqual(kern_env["env"]["MAKEFLAGS"], "-j3")

    def test_feasibility_and_swap_planner(self) -> None:
        snap = {
            "arch": "aarch64",
            "cpu_cores": 7,
            "memory": {"mem_total_mb": 7168, "swap_total_mb": 0},
            "disk": {"free_gb": 178.0},
        }
        rom_local = assess_feasibility("rom", snap, preflight={"tools": {}}, execution_mode="local")
        self.assertFalse(rom_local["can_proceed_local"])
        self.assertEqual(rom_local["status"], "CLOUD_RECOMMENDED")

        rom_cloud = assess_feasibility("rom", snap, preflight={"tools": {}}, execution_mode="cloud_github")
        self.assertTrue(rom_cloud["can_proceed_local"])
        self.assertEqual(rom_cloud["status"], "READY_CLOUD")

        kern_missing = assess_feasibility(
            "kernel",
            snap,
            preflight={"tools": {}, "missing_kernel_packages": ["clang", "lld"]},
            execution_mode="local",
        )
        self.assertFalse(kern_missing["can_proceed_local"])
        self.assertEqual(kern_missing["status"], "NEEDS_SETUP")

        swap_need = analyze_swap_need("rom", snap)
        self.assertTrue(swap_need["needs_swap"])
        self.assertEqual(swap_need["recommended_total_swap_gb"], 24)

        scripts = generate_swap_script("/swapfile.romforge", size_gb=16)
        self.assertIn("sudo mkswap", scripts["setup_script"])
        self.assertIn("non-sparse zero-filled blocks", scripts["setup_script"])
        self.assertIn("sudo swapoff", scripts["teardown_script"])

    def test_live_snapshot(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            snap = collect_snapshot(Path(tmp))
            self.assertGreater(snap["cpu_cores"], 0)
            self.assertGreater(snap["memory"]["mem_total_mb"], 0)
            self.assertGreater(snap["disk"]["total_gb"], 0)


if __name__ == "__main__":
    unittest.main()
