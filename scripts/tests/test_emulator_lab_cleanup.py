import importlib.util
from pathlib import Path
import tempfile
import unittest


spec = importlib.util.spec_from_file_location("emulator_lab", Path(__file__).parents[1] / "run_emulator_lab.py")
lab = importlib.util.module_from_spec(spec)
spec.loader.exec_module(lab)


class EmulatorLabCleanupTest(unittest.TestCase):
    def test_removes_disks_and_snapshot_memory_but_preserves_evidence(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            generated = ["userdata-qemu.img", "cache.img.qcow2", "snapshots/default_boot/ram.bin"]
            retained = ["config.ini", "hardware-qemu.ini", "diagnostics/result.json", "emulator.log"]
            for name in generated + retained:
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(b"test")
            result = lab.discard_generated_disks(root)
            self.assertEqual({item["path"] for item in result["files"]}, set(generated))
            self.assertTrue(all((root / name).is_file() for name in retained))
            self.assertEqual(lab.discard_generated_disks(root)["files"], [])

    def test_never_follows_file_or_directory_symlinks(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "lab"
            root.mkdir()
            outside = Path(temporary) / "outside"
            outside.mkdir()
            disk = outside / "userdata.img"
            disk.write_bytes(b"preserve")
            (root / "linked.img").symlink_to(disk)
            (root / "snapshots").symlink_to(outside, target_is_directory=True)
            self.assertEqual(lab.discard_generated_disks(root)["files"], [])
            self.assertEqual(disk.read_bytes(), b"preserve")

    def test_rejects_symlink_lab_root(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            alias = root / "alias"
            alias.symlink_to(root, target_is_directory=True)
            with self.assertRaises(ValueError):
                lab.discard_generated_disks(alias)


if __name__ == "__main__":
    unittest.main()
