#!/usr/bin/env python3
"""Run Phase F native components and the populated low-RAM application journey on an isolated TV."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys

import run_phase_f_device as device
from verification import source_snapshot, collect_files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--journey-only", action="store_true", help="Rerun only the application journey; no component/startup acceptance is implied")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=False)
    root = Path.cwd()
    serial = os.environ["ANDROID_SERIAL"]
    adb = device.get_adb(serial)
    result = {"status": "INCOMPLETE", "serial": serial, "scope": "journey_only" if args.journey_only else "full", "source_before": source_snapshot(root)}

    def install(folder):
        metadata = json.loads((Path(folder) / "output-metadata.json").read_text())
        for item in metadata["elements"]:
            device.run_cmd(adb + ["install", "-r", "-t", str(Path(folder) / item["outputFile"])])

    try:
        result["artifacts"] = collect_files([
            "app/build/outputs/apk/debug/*.apk", "app/build/outputs/apk/androidTest/debug/*.apk",
            "app/build/outputs/apk/benchmarkRelease/*.apk", "benchmark/build/outputs/apk/benchmarkRelease/*.apk",
        ], root)
        device.run_cmd(adb + ["shell", "logcat", "-b", "events", "-c"])
        if not args.journey_only:
            device.install_apks(adb)
            for engine, method in [("exoplayer", "media3TenCyclePlaybackLeakAndPeakMemory"), ("vlc", "vlcTenCyclePlaybackLeakAndPeakMemory")]:
                passed = device.run_instrumentation_test(adb,
                    "com.idealplayer.app.core.player.PlaybackLeakCycleTest#" + method, args.out / (engine + ".log"))
                result[engine + "_runner_passed"] = passed
                if not passed:
                    raise RuntimeError(engine + " component failed; retain its log and stop")
            device.run_cmd(adb + ["pull", "/sdcard/Android/data/com.idealplayer.app.debug/files/phase-f", str(args.out / "components")])
            for engine in ("exoplayer", "vlc"):
                data = json.loads((args.out / "components" / ("playback_leak_" + engine + ".json")).read_text())
                assert data["process_name"] == "com.idealplayer.app.debug"
                assert [r["cycle"] for r in data["cycles"]] == list(range(1, 11))
                assert data["surface_release"] == "MEASURED_ZERO_ATTACHED_SURFACES_AND_ENGINE_REFERENCES"
                assert all(r["released_surface_count"] == 0 and len(r["active_samples"]) >= 3 for r in data["cycles"])
                result[engine] = data["summary"]
            startup = args.out / "startup"
            startup.mkdir()
            result["startup"] = device.measure_startup(adb, startup)
            assert result["startup"]["cold"]["pass_emulator_budget"] and result["startup"]["warm"]["pass_budget"]
            device.run_cmd(adb + ["shell", "am", "force-stop", "com.idealplayer.app.debug"])
        install("app/build/outputs/apk/benchmarkRelease")
        install("benchmark/build/outputs/apk/benchmarkRelease")
        # Keep platform animation defaults for the application journey and raw frame evidence.
        for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            device.run_cmd(adb + ["shell", "settings", "put", "global", setting, "1"])
        # This package contains only the lab harness. Earlier outputs are already archived on
        # the host; remove them so a partial retry cannot inherit a previous run's measurements.
        device.run_cmd(adb + ["shell", "rm", "-rf", "/sdcard/Android/data/com.idealplayer.app.benchmark/files/phase-f"])
        command = adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class",
            "com.idealplayer.app.benchmark.TvMacrobenchmark#lowRamPlaybackJourneyMemory",
            "com.idealplayer.app.benchmark/androidx.test.runner.AndroidJUnitRunner"]
        run = subprocess.run(command, capture_output=True, text=True, timeout=1200)
        (args.out / "low-ram.log").write_text(run.stdout + run.stderr)
        device.run_cmd(adb + ["pull", "/sdcard/Android/data/com.idealplayer.app.benchmark/files/phase-f", str(args.out / "journey")], check=False)
        assert run.returncode == 0 and "OK (1 test)" in run.stdout and "FAILURES!!!" not in run.stdout
        journey = json.loads((args.out / "journey" / "low-ram-journey.json").read_text())
        assert journey["status"] == "PASS" and len(journey["loops"]) == 4
        assert all(r["confirmed_zaps"] == 10 and r["idle_ms"] == 60000 for r in journey["loops"])
        for row in journey["loops"]:
            raw = (args.out / "journey" / ("loop-" + str(row["loop"]) + "-meminfo.txt")).read_text()
            assert device.parse_meminfo(raw)["total_pss_kb"] == row["settled_pss_kb"], "PSS summary differs from its raw sample"
        result["low_ram"] = journey
        frames = device.run_cmd(adb + ["shell", "dumpsys", "gfxinfo", "com.idealplayer.app"]).stdout
        (args.out / "gfxinfo.txt").write_text(frames)
        result["frame_performance"] = "MEASURED_NON_GATING_EMULATOR_RESULT"
        result["physical_release_gates"] = ["physical startup <2500 ms", "hardware frame timings", "profiled vs unprofiled physical comparison"]
        result["status"] = "PASS"
    except Exception as error:
        result["status"] = "FAIL"
        result["error"] = repr(error)
    finally:
        if result["status"] != "PASS":
            for package, folder in (("com.idealplayer.app.debug", "components-on-failure"), ("com.idealplayer.app.benchmark", "journey-on-failure")):
                device.run_cmd(adb + ["pull", "/sdcard/Android/data/" + package + "/files/phase-f", str(args.out / folder)], check=False)
            (args.out / "failure-logcat.txt").write_text(device.run_cmd(adb + ["shell", "logcat", "-d"], check=False).stdout)
        events = args.out / "events.log"
        events.write_text(device.run_cmd(adb + ["shell", "logcat", "-b", "events", "-d"], check=False).stdout)
        result["events"] = {pkg: device.analyze_events(events, pkg) for pkg in ("com.idealplayer.app.debug", "com.idealplayer.app")}
        if any(row["target_anr_count"] or row["target_crash_count"] for row in result["events"].values()):
            result["status"] = "FAIL"
        result["source_after"] = source_snapshot(root)
        if result["source_after"]["source_sha256"] != result["source_before"]["source_sha256"]:
            result["status"] = "FAIL"
            result["source_changed_during_run"] = True
        (args.out / "result.json").write_text(json.dumps(result, indent=2) + "\n")
        print("PHASE_F_DEVICE", result["status"], flush=True)
    return 0 if result["status"] == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
