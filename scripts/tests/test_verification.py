import json
from pathlib import Path
import subprocess
import struct
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
from resolve_apk import resolve_apk
from verification import junit_summary, skip_policy, evaluate_skips, auxv_page_size, device_page_size
from analyze_android_events import analyze


class ArtifactSelectionTest(unittest.TestCase):
    def test_metadata_selects_unsigned_even_when_stale_signed_apk_exists(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in ["app-release.apk", "app-release-unsigned.apk"]:
                (root / name).write_bytes(b"synthetic apk")
            metadata = root / "output-metadata.json"
            for selected in ["app-release-unsigned.apk", "app-release.apk"]:
                metadata.write_text(json.dumps({"artifactType": {"type": "APK"}, "variantName": "release", "elements": [{"outputFile": selected, "filters": []}]}))
                self.assertEqual(resolve_apk(metadata), root / selected)

    def test_missing_wrong_variant_and_ambiguous_artifact_fail_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "stale.apk").touch()
            metadata = root / "output-metadata.json"
            for variant, elements in [
                ("debug", [{"outputFile": "stale.apk"}]),
                ("release", [{"outputFile": "missing.apk"}]),
                ("release", [{"outputFile": "stale.apk", "filters": [{"filterType": "ABI"}]}]),
                ("release", [{"outputFile": "stale.apk"}] * 2),
            ]:
                metadata.write_text(json.dumps({"artifactType": {"type": "APK"}, "variantName": variant, "elements": elements}))
                with self.assertRaises(ValueError):
                    resolve_apk(metadata)


class DevicePageSizeTest(unittest.TestCase):
    def test_kernel_vector_supports_32_and_64_bit_processes_and_16k(self):
        for encoding in ('<II', '<QQ'):
            for size in (4096, 16384, 65536):
                vector = b''.join(struct.pack(encoding, *pair) for pair in [(3, 123456), (6, size), (0, 0)])
                self.assertEqual(auxv_page_size(vector), str(size))

    def test_missing_truncated_and_invalid_page_sizes_fail_closed(self):
        for vector in (b'', b'invalid', struct.pack('<II', 6, 4096),
                       struct.pack('<IIII', 6, 123, 0, 0), struct.pack('<IIII', 3, 4096, 0, 0)):
            with self.subTest(vector=vector), self.assertRaises(ValueError):
                auxv_page_size(vector)

    def test_getconf_failure_uses_device_auxv_and_records_its_source(self):
        prefix = ['adb', '-s', 'emulator-5556']
        with patch('verification.capture', side_effect=subprocess.CalledProcessError(127, 'getconf')), \
             patch('verification.subprocess.check_output', return_value=struct.pack('<IIII', 6, 4096, 0, 0)) as read:
            self.assertEqual(device_page_size(prefix), ('4096', '/proc/self/auxv:AT_PAGESZ'))
            read.assert_called_once_with(prefix + ['exec-out', 'cat', '/proc/self/auxv'], timeout=30)

    def test_getconf_success_is_validated_and_does_not_invoke_fallback(self):
        with patch('verification.capture', return_value='16384'), patch('verification.subprocess.check_output') as read:
            self.assertEqual(device_page_size(['adb']), ('16384', 'getconf PAGE_SIZE'))
            read.assert_not_called()
        with patch('verification.capture', return_value='unknown'), self.assertRaises(ValueError):
            device_page_size(['adb'])


class EvidenceTest(unittest.TestCase):
    def test_older_tv_image_is_identified_by_measured_leanback_feature(self):
        allowed = skip_policy(SCRIPTS / 'ci_skip_policy.json', 'tv-smoke', {
            'ro.build.characteristics': 'emulator',
            'pm list features': 'feature:android.software.leanback\nfeature:android.hardware.screen.landscape',
        })
        self.assertTrue(allowed)
        with self.assertRaises(ValueError):
            skip_policy(SCRIPTS / 'ci_skip_policy.json', 'mobile-smoke', {
                'ro.build.characteristics': 'emulator', 'pm list features': 'feature:android.software.leanback'})

    def test_skips_are_denied_by_default_and_reasoned_when_explicit(self):
        summary = {"tests": 3, "skipped": ['S#mobile', 'S#broken']}
        result = evaluate_skips(summary, {'S#mobile': 'Phone-only case'})
        self.assertEqual(result['unexpected'], ['S#broken'])
        self.assertEqual(result['expected'], {'S#mobile': 'Phone-only case'})
        self.assertEqual(result['executed_cases'], 1)
        self.assertEqual(evaluate_skips(summary, {})['unexpected'], summary['skipped'])

    def test_skip_policy_requires_matching_verified_device_and_exact_case_names(self):
        path = SCRIPTS / 'ci_skip_policy.json'
        allowed = skip_policy(path, 'tv-smoke', {'ro.build.characteristics': 'tv'})
        self.assertIn('com.idealplayer.app.MobileWindowRuntimeTest#mobileActivitySurvivesPortraitAndLandscapeWithoutTvLock', allowed)
        for device in (None, {}, {'ro.build.characteristics': 'phone'}):
            with self.subTest(device=device), self.assertRaises(ValueError):
                skip_policy(path, 'tv-smoke', device)
        with tempfile.TemporaryDirectory() as directory:
            policy = Path(directory)/'policy.json'
            policy.write_text(json.dumps({'schema_version': 1, 'profiles': {'tv': {
                'device_family': 'tv', 'allowed_skips': {'S#*': 'too broad'}}}}))
            with self.assertRaises(ValueError):
                skip_policy(policy, 'tv', {'ro.build.characteristics': 'tv'})

    def test_target_android_event_fails_cli_but_keeps_diagnostics(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            event_log = root / "events.log"
            output = root / "summary.json"
            for process_name, expected_exit in [("com.idealplayer.app", 1), ("com.google.android.gms", 0)]:
                event_log.write_text(f"09-07 I am_anr : [0,1,{process_name},reason]\n")
                result = subprocess.run([
                    sys.executable, str(SCRIPTS / "analyze_android_events.py"),
                    "--input", str(event_log), "--package", "com.idealplayer.app",
                    "--output", str(output),
                ], capture_output=True)
                self.assertEqual(result.returncode, expected_exit)
                self.assertEqual(json.loads(output.read_text())["target_anr_count"], expected_exit)

    def test_android_events_separate_target_from_external_system_events(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "events.log"
            path.write_text(
                "09-07 I am_anr  : [0,1,com.idealplayer.app,reason]\n"
                "09-07 I am_anr  : [0,2,com.google.android.gms.persistent,reason]\n"
                "09-07 I am_crash: [0,3,com.idealplayer.app,reason]\n"
                "09-07 I am_crash: [0,4,com.idealplayer.app.attacker,reason]\n"
            )
            result = analyze(path, "com.idealplayer.app")
            self.assertEqual(result["event_count"], 4)
            self.assertEqual(result["target_anr_count"], 1)
            self.assertEqual(result["target_crash_count"], 1)
            self.assertEqual(result["external_anr_count"], 1)
            self.assertEqual(result["external_crash_count"], 1)
            self.assertEqual(len(result["records"][0]["line_sha256"]), 64)

    def test_stale_passing_xml_cannot_prove_current_run(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "TEST-old.xml").write_text('<testsuite><testcase name="old" /></testsuite>')
            result = junit_summary(["TEST-*.xml"], root, time.time_ns() + 1_000_000)
            self.assertEqual(result["tests"], 0)
            self.assertTrue(result["problems"])

    def test_failure_error_and_skip_are_not_silently_counted_as_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "TEST-new.xml").write_text('<testsuite><testcase name="ok"/><testcase name="bad"><failure/></testcase><testcase name="broken"><error/></testcase><testcase name="tvOnly"><skipped/></testcase></testsuite>')
            result = junit_summary(["TEST-*.xml"], root, 0)
            self.assertEqual(result["tests"], 4)
            self.assertEqual(len(result["failures"]), 2)
            self.assertEqual(result["skipped"], ["#tvOnly"])

    def run_in_repository(self, code, interrupt=False, junit=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            subprocess.run(["git", "init", "-q", str(root)], check=True)
            subprocess.run(["git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", "fixture", "--allow-empty"], cwd=root, check=True)
            (root / ".gitignore").write_text("build/\n")
            output = root / "build/evidence"
            command = [sys.executable, str(SCRIPTS / "verification.py"), "--out", str(output), "--variant", "test"]
            if junit:
                command += ['--junit', 'build/TEST-current.xml']
            command += ["--", sys.executable, "-c", code]
            process = subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            if interrupt:
                deadline = time.monotonic() + 10
                while not (output / "command.log").exists():
                    if process.poll() is not None or time.monotonic() > deadline:
                        self.fail("Runner did not start")
                    time.sleep(0.05)
                process.terminate()
            stdout, stderr = process.communicate(timeout=20)
            self.assertTrue((output / "result.json").exists(), (stdout, stderr))
            return process.returncode, json.loads((output / "result.json").read_text())

    def test_nonzero_command_preserves_failure_and_exact_command(self):
        code = "raise SystemExit(7)"
        exit_code, result = self.run_in_repository(code)
        self.assertNotEqual(exit_code, 0)
        self.assertEqual(result["exit_code"], 7)
        self.assertEqual(result["status"], "FAIL")
        self.assertEqual(result["command"][-1], code)

    def test_successful_command_with_unexpected_skip_fails_verification_cli(self):
        code = "from pathlib import Path; Path('build/TEST-current.xml').write_text('<testsuite><testcase classname=\"S\" name=\"ok\"/><testcase classname=\"S\" name=\"skipped\"><skipped/></testcase></testsuite>')"
        exit_code, result = self.run_in_repository(code, junit=True)
        self.assertNotEqual(exit_code, 0)
        self.assertEqual(result['exit_code'], 0)
        self.assertEqual(result['status'], 'FAIL')
        self.assertEqual(result['skip_evaluation']['unexpected'], ['S#skipped'])

    def test_interrupted_command_leaves_incomplete_evidence(self):
        exit_code, result = self.run_in_repository("import time; time.sleep(30)", interrupt=True)
        self.assertNotEqual(exit_code, 0)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertIn("finished_at", result)

    def test_source_change_during_successful_command_invalidates_evidence(self):
        exit_code, result = self.run_in_repository("from pathlib import Path; Path('unexpected.txt').write_text('changed')")
        self.assertNotEqual(exit_code, 0)
        self.assertEqual(result["status"], "FAIL")
        self.assertTrue(result["source_changed_during_run"])


if __name__ == "__main__":
    unittest.main()
