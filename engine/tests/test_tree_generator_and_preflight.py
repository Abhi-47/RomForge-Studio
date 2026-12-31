import tempfile
import unittest
from pathlib import Path

from romforge.device_probe import inspect_local_tree
from romforge.preflight import audit_environment
from romforge.tree_generator import DeviceSpec, generate_rom_tree_bundle


class TreeGeneratorAndPreflightTests(unittest.TestCase):
    def test_generate_rom_tree_bundle(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            spec = DeviceSpec(
                codename="eqe",
                brand="motorola",
                manufacturer="motorola",
                model="Motorola Edge 50 Pro",
                platform="crow",
                rom_prefix="lineage",
                branch="lineage-22.1",
            )
            out_dir = Path(tmp) / "motorola_eqe"
            result = generate_rom_tree_bundle(spec, output_dir=out_dir)
            self.assertEqual(result["lunch_target"], "lineage_eqe-userdebug")
            self.assertTrue((out_dir / "BoardConfig.mk").exists())
            self.assertTrue((out_dir / "AndroidProducts.mk").exists())
            self.assertTrue((out_dir / "lineage_eqe.mk").exists())
            self.assertTrue((out_dir / "device.mk").exists())
            self.assertTrue((out_dir / "roomservice.xml").exists())
            self.assertIn("device/motorola/eqe", (out_dir / "roomservice.xml").read_text(encoding="utf-8"))

    def test_inspect_real_eqe_tree_if_present(self) -> None:
        eqe_dir = Path("/home/ubuntu/logs/twrp_device_motorola_eqe")
        if not eqe_dir.exists():
            self.skipTest("twrp_device_motorola_eqe not present")
        info = inspect_local_tree(eqe_dir)
        self.assertTrue(info["exists"])
        self.assertTrue(info["files"]["BoardConfig.mk"])
        self.assertTrue(info["files"]["test_tree.py"])
        self.assertEqual(info["board"].get("TARGET_ARCH"), "arm64")

    def test_preflight_audit(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            audit = audit_environment(tmp)
            self.assertIn("tools", audit)
            self.assertTrue(audit["tools"]["python3"])
            self.assertTrue(audit["tools"]["git"])


if __name__ == "__main__":
    unittest.main()
