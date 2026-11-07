import os
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verification import retain_evidence


class RetainedEvidenceTest(unittest.TestCase):
    def test_stage_evidence_survives_later_gradle_output_replacement(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "connected" / "memory.json"
            source.parent.mkdir()
            source.write_text('{"cycle":10}')
            report = retain_evidence(["connected/**"], root, root / "stage", 0)
            source.write_text("next engine")
            copy = Path(report["files"][0]["archived_path"])
            self.assertEqual(copy.read_text(), '{"cycle":10}')

    def test_old_run_files_are_identified_and_not_reused(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "old.png"
            source.write_bytes(b"synthetic")
            os.utime(source, ns=(1, 1))
            report = retain_evidence(["*.png"], root, root / "stage", 2)
            self.assertEqual(report["files"], [])
            self.assertEqual(report["stale_files_excluded"], ["old.png"])

    def test_diagnostic_symlink_cannot_archive_outside_workspace(self):
        with tempfile.TemporaryDirectory() as directory:
            parent = Path(directory)
            root = parent / "workspace"
            root.mkdir()
            outside = parent / "outside.txt"
            outside.write_text("synthetic")
            (root / "linked.txt").symlink_to(outside)
            with self.assertRaises(ValueError):
                retain_evidence(["*.txt"], root, root / "stage", 0)


if __name__ == "__main__":
    unittest.main()
