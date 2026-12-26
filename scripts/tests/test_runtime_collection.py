"""Regression cases for the final verification batch; no emulator/Gradle is required."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
from analyze_android_events import analyze


class EventOwnershipTest(unittest.TestCase):
    def report(self, lines):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "events.log"
            path.write_text(lines)
            return analyze(path, "com.idealplayer.app")

    def test_exception_mention_does_not_change_process_ownership(self):
        report = self.report(
            "I am_crash : [0,7,com.android.systemui,0,Exception,com.idealplayer.app,File,1]\n"
            "I am_anr : [0,8,com.idealplayer.application,0,com.idealplayer.app.debug]\n"
        )
        self.assertEqual(report["target_event_count"], 0)
        self.assertEqual(report["external_event_count"], 2)

    def test_debug_and_remote_processes_belong_to_target(self):
        report = self.report(
            "I am_anr : [0,7,com.idealplayer.app:playback,0,timeout]\n"
            "I/am_crash( 42): [0,8,com.idealplayer.app.debug:worker,0,Exception,message,File,1]\n"
        )
        self.assertEqual(report["target_anr_count"], 1)
        self.assertEqual(report["target_crash_count"], 1)

    def test_truncated_or_unknown_records_are_not_cleared_as_external(self):
        report = self.report("I am_anr : [0,7,com.idealplayer.app,unfinished\nI am_crash : malformed\n")
        self.assertEqual(report["unclassified_event_count"], 2)
        self.assertEqual(report["external_event_count"], 0)
        self.assertNotIn("unfinished", json.dumps(report))


class RuntimeCollectionTest(unittest.TestCase):
    def run_fixture(self, *, failed_stage="", event="", collection_fails=False, family="mobile"):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "scripts").mkdir()
            for name in ("run_connected_smoke.sh", "collect_android_events.sh", "analyze_android_events.py"):
                shutil.copy2(SCRIPTS / name, root / "scripts" / name)
            fake_bin = root / "bin"
            fake_bin.mkdir()
            calls = root / "calls.txt"
            (root / "events.log").write_text(event)
            fake_python = fake_bin / "python3"
            fake_python.write_text(f"#!{sys.executable}\n" + '''import os, sys
from pathlib import Path
if sys.argv[1] == "scripts/verification.py":
    stage = sys.argv[sys.argv.index("--out") + 1].rsplit("/", 1)[-1]
    with Path(os.environ["CALL_LOG"]).open("a") as log:
        log.write(stage + "\\n")
    sys.exit(7 if stage == os.environ["FAILED_STAGE"] else 0)
os.execv(sys.executable, [sys.executable, *sys.argv[1:]])
''')
            fake_adb = fake_bin / "adb"
            fake_adb.write_text(f"#!{sys.executable}\n" + '''import os, sys
from pathlib import Path
if "get-serialno" in sys.argv:
    print("emulator-5580")
elif "getprop" in sys.argv:
    print("26")
elif "logcat" in sys.argv:
    if os.environ["COLLECTION_FAILS"] == "1":
        sys.exit(1)
    print(Path(os.environ["EVENT_LOG"]).read_text(), end="")
elif "dumpsys" in sys.argv:
    print("No ANR has occurred")
else:
    sys.exit(2)
''')
            for executable in (fake_python, fake_adb):
                executable.chmod(0o755)
            env = {**os.environ, "PATH": str(fake_bin) + os.pathsep + os.environ["PATH"],
                   "ANDROID_SERIAL": "emulator-5580", "CALL_LOG": str(calls),
                   "FAILED_STAGE": failed_stage, "EVENT_LOG": str(root / "events.log"),
                   "COLLECTION_FAILS": "1" if collection_fails else "0"}
            result = subprocess.run(
                ["bash", "scripts/run_connected_smoke.sh", family, "26", "pixel_2"],
                cwd=root, env=env, capture_output=True, text=True, timeout=15,
            )
            output = root / f"build/verification/{family}-runtime"
            summary = json.loads((output / "android-events-summary.json").read_text())
            collection = json.loads((output / "collection-status.json").read_text())
            return result.returncode, calls.read_text().splitlines(), summary, collection

    def test_early_failure_still_runs_later_stages_and_preserves_original_exit(self):
        code, calls, summary, _ = self.run_fixture(
            failed_stage="mobile-debug", event="I am_anr : [0,7,com.idealplayer.app,0,timeout]\n")
        self.assertEqual(code, 7)
        self.assertEqual(calls, ["mobile-debug", "mobile-memory-media3", "mobile-memory-vlc",
                                 "mobile-startup", "mobile-playback"])
        self.assertEqual(summary["target_anr_count"], 1)

    def test_playback_crash_fails_an_otherwise_successful_matrix_cell(self):
        code, calls, summary, _ = self.run_fixture(event="I am_crash : [0,7,com.idealplayer.app,0,Exception]\n")
        self.assertEqual(calls[-1], "mobile-playback")
        self.assertEqual(code, 1)
        self.assertEqual(summary["target_crash_count"], 1)

    def test_tv_fixture_also_gets_end_of_run_collection(self):
        code, calls, summary, _ = self.run_fixture(family="tv")
        self.assertEqual(code, 0)
        self.assertEqual(calls, ["tv-debug", "tv-memory-media3", "tv-memory-vlc", "tv-fixture", "tv-playback"])
        self.assertEqual(summary["event_count"], 0)

    def test_adb_collection_failure_does_not_pass_as_empty_log(self):
        code, _, summary, collection = self.run_fixture(collection_fails=True)
        self.assertEqual(summary["event_count"], 0)
        self.assertEqual(code, 1)
        self.assertEqual(collection["logcat_exit_code"], 1)
        self.assertEqual(collection["analysis_exit_code"], 0)
        self.assertEqual(collection["diagnostics_exit_code"], 1)

    def test_malformed_events_fail_the_runtime_gate(self):
        code, _, summary, _ = self.run_fixture(event="I am_anr : malformed\n")
        self.assertEqual(code, 1)
        self.assertEqual(summary["unclassified_event_count"], 1)


if __name__ == "__main__":
    unittest.main()
