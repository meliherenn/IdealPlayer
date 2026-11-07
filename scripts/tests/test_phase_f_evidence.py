from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_phase_f_device as device
import verify_phase_f as driver


class PhaseFEvidenceTest(unittest.TestCase):
    def test_meminfo_parses_swap_pss_and_keeps_missing_values_unknown(self):
        sample = device.parse_meminfo("Java Heap: 8520\nTOTAL PSS: 150119 TOTAL RSS: 127544 TOTAL SWAP PSS: 74301")
        self.assertEqual(sample["total_pss_kb"], 150119)
        self.assertEqual(sample["total_swap_kb"], 74301)
        self.assertIsNone(sample["native_heap_kb"])
        self.assertIsNone(device.parse_meminfo("No process found")["total_pss_kb"])
        self.assertEqual(device.parse_meminfo("TOTAL SWAP (KB): 12")["total_swap_kb"], 12)

    @patch.object(device.time, "sleep")
    @patch.object(device, "run_cmd")
    def test_missing_startup_timings_cannot_pass_with_zero_median(self, run, sleep):
        run.return_value = subprocess.CompletedProcess([], 0, "WaitTime: 100\n", "")
        with tempfile.TemporaryDirectory() as directory:
            result = device.measure_startup([], Path(directory))
        self.assertIsNone(result["cold"]["median_ms"])
        self.assertFalse(result["cold"]["pass_emulator_budget"])
        self.assertFalse(result["warm"]["pass_budget"])

    @patch.object(device.time, "sleep")
    @patch.object(device, "run_cmd")
    def test_launch_home_snapshot_is_not_a_completed_low_ram_journey(self, run, sleep):
        run.return_value = subprocess.CompletedProcess([], 0, "TOTAL PSS: 150119 TOTAL SWAP PSS: 74301", "")
        with tempfile.TemporaryDirectory() as directory:
            result = device.run_low_ram_journey([], Path(directory))
        self.assertTrue(result["pass_280mb_budget"])
        self.assertFalse(result["journey_complete"])
        self.assertIn("zap", result["missing_steps"])
        run.return_value = subprocess.CompletedProcess([], 0, "No process found", "")
        with tempfile.TemporaryDirectory() as directory:
            result = device.run_low_ram_journey([], Path(directory))
        self.assertFalse(result["pass_280mb_budget"])

    def stress_result(self, exit_code=0, stale=False, skipped=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            report = root / "app/build/test-results/testDebugUnitTest/TEST-com.idealplayer.app.data.repository.CatalogStressBenchmarkTest.xml"
            report.parent.mkdir(parents=True)
            output = root / "evidence"
            output.mkdir()
            def run(*args, **kwargs):
                report.write_text('<testsuite><testcase name="a"/><testcase name="b"/><testcase name="c">' + ('<skipped/>' if skipped else '') + '</testcase></testsuite>')
                if stale:
                    os.utime(report, ns=(1, 1))
                return subprocess.CompletedProcess([], exit_code, "synthetic Gradle output", "")
            with patch.object(driver, "ROOT", root), patch.object(driver, "run_command", run):
                return driver.run_jvm_catalog_stress(output)

    def test_nonzero_gradle_exit_invalidates_passing_xml(self):
        self.assertEqual(self.stress_result(exit_code=7)["status"], "FAIL")

    def test_stale_xml_is_not_a_new_benchmark(self):
        self.assertEqual(self.stress_result(stale=True)["status"], "FAIL")

    def test_skipped_stress_case_cannot_pass(self):
        self.assertEqual(self.stress_result(skipped=True)["status"], "FAIL")

    def test_fresh_successful_stress_cases_pass(self):
        self.assertEqual(self.stress_result()["status"], "PASS")


if __name__ == "__main__":
    unittest.main()
