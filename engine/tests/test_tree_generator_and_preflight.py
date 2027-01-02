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

    def test_inspect_tree_and_discover_handles_unreadable_paths(self) -> None:
        from romforge.device_probe import discover_device_trees
        with tempfile.TemporaryDirectory() as tmp:
            tree = Path(tmp) / "twrp_device_demo_eqe"
            (tree / "scripts").mkdir(parents=True)
            (tree / "BoardConfig.mk").write_text("TARGET_ARCH := arm64\nAB_OTA_UPDATER := true\n", encoding="utf-8")
            (tree / "twrp_eqe.mk").write_text("PRODUCT_DEVICE := eqe\nPRODUCT_NAME := twrp_eqe\n", encoding="utf-8")
            (tree / "AndroidProducts.mk").write_text("PRODUCT_MAKEFILES := $(LOCAL_DIR)/twrp_eqe.mk\n", encoding="utf-8")
            (tree / "scripts" / "test_tree.py").write_text("print('ok')\n", encoding="utf-8")

            info = inspect_local_tree(tree)
            self.assertTrue(info["exists"])
            self.assertTrue(info["files"]["BoardConfig.mk"])
            self.assertTrue(info["files"]["test_tree.py"])
            self.assertEqual(info["board"].get("TARGET_ARCH"), "arm64")

            discovered = discover_device_trees([Path(tmp), Path("/nonexistent/romforge/path")])
            self.assertEqual(len(discovered), 1)
            self.assertEqual(discovered[0]["name"], "twrp_device_demo_eqe")

    def test_preflight_audit(self) -> None:
        from romforge.preflight import build_install_script
        with tempfile.TemporaryDirectory() as tmp:
            audit = audit_environment(tmp)
            self.assertIn("tools", audit)
            self.assertTrue(audit["tools"]["python3"])
            self.assertTrue(audit["tools"]["git"])
            plan = build_install_script("kernel", tmp)
            self.assertIn("needed", plan)


if __name__ == "__main__":
    unittest.main()
