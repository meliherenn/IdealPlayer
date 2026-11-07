#!/usr/bin/env python3
"""
PHASE F End-to-End Verification Driver.

Runs:
1. JVM Catalog Stress Benchmark (20k catalog + 100k EPG + Paged Query Latencies + Staging Safety).
2. Assembles Debug and AndroidTest APKs.
3. Spawns isolated Low-RAM TV Emulator (1024MB RAM profile).
4. Runs Media3 & LibVLC 10-Cycle Playback Leak and Peak Memory Breakdown tests.
5. Runs Low-RAM TV Journey and captures Total PSS & memory breakdown under 280MB budget.
6. Analyzes events for zero crashes and zero ANRs.
7. Produces consolidated machine-readable evidence under build/phase-f-YYYY-MM-DD/.
"""
import argparse
import datetime
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from verification import source_snapshot

ROOT = Path(__file__).resolve().parents[1]
SCRIPTS = ROOT / "scripts"


def run_command(cmd, cwd=ROOT, check=True):
    print(f">> Executing: {' '.join(str(c) for c in cmd)}")
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)
    if check and r.returncode != 0:
        print(f"FAILED (code {r.returncode}):\n{r.stdout}\n{r.stderr}", file=sys.stderr)
        raise RuntimeError(f"Command failed: {' '.join(str(c) for c in cmd)}")
    return r


def run_jvm_catalog_stress(out_dir):
    print("\n--- 1. JVM Catalog & EPG Stress Benchmark ---")
    started_ns = time.time_ns()
    gradle_cmd = ["./gradlew", "testDebugUnitTest", "--rerun", "--tests", "com.idealplayer.app.data.repository.CatalogStressBenchmarkTest"]
    r = run_command(gradle_cmd, check=False)
    (out_dir / "jvm_catalog_stress.log").write_text(r.stdout + "\n" + r.stderr)

    report_path = ROOT / "app/build/test-results/testDebugUnitTest/TEST-com.idealplayer.app.data.repository.CatalogStressBenchmarkTest.xml"
    if not report_path.exists():
        return {"status": "FAIL", "error": "JUnit report not found"}

    shutil.copy2(report_path, out_dir / "TEST-CatalogStressBenchmarkTest.xml")
    try:
        doc = ET.parse(report_path)
    except ET.ParseError:
        return {"status": "FAIL", "exit_code": r.returncode, "error": "Malformed JUnit report"}
    failures = doc.findall(".//failure")
    errors = doc.findall(".//error")
    test_cases = doc.findall(".//testcase")
    skipped = doc.findall(".//skipped")
    fresh = report_path.stat().st_mtime_ns >= started_ns

    passed = r.returncode == 0 and fresh and not failures and not errors and not skipped and len(test_cases) == 3
    return {
        "status": "PASS" if passed else "FAIL",
        "tests_count": len(test_cases),
        "failures_count": len(failures),
        "errors_count": len(errors),
        "skipped_count": len(skipped),
        "report_fresh": fresh,
        "exit_code": r.returncode
    }


def build_apks(out_dir):
    print("\n--- 2. Build Debug & AndroidTest APKs ---")
    cmd = ["./gradlew", "assembleDebug", "assembleDebugAndroidTest"]
    r = run_command(cmd, check=False)
    (out_dir / "build_apks.log").write_text(r.stdout + "\n" + r.stderr)
    return r.returncode == 0


def run_device_lab(out_dir, memory_mb=1024):
    print(f"\n--- 3. Low-RAM TV Emulator Lab ({memory_mb}MB RAM) ---")
    lab_out = out_dir / "emulator_lab"
    device_out = out_dir / "device_results"

    if lab_out.exists():
        shutil.rmtree(lab_out)
    if device_out.exists():
        shutil.rmtree(device_out)

    cmd = [
        sys.executable, str(SCRIPTS / "run_emulator_lab.py"),
        "--avd", "Television_1080p",
        "--memory", str(memory_mb),
        "--out", str(lab_out),
        "--",
        sys.executable, str(SCRIPTS / "run_phase_f_device.py"),
        "--out", str(device_out)
    ]
    r = run_command(cmd, check=False)
    (out_dir / "run_device_lab.log").write_text(r.stdout + "\n" + r.stderr)

    if r.returncode != 0:
        return {"status": "FAIL", "error": f"run_emulator_lab failed (exit code {r.returncode})"}

    device_summary_path = device_out / "device_run_summary.json"
    if device_summary_path.exists():
        try:
            return json.loads(device_summary_path.read_text())
        except Exception as e:
            return {"status": "FAIL", "error": f"Corrupt summary: {e}"}
    return {"status": "FAIL", "error": "Device run summary not generated"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=None)
    parser.add_argument("--memory", type=int, default=1024)
    args = parser.parse_args()

    date_str = datetime.date.today().isoformat()
    out_dir = args.out or (ROOT / "build" / f"phase-f-{date_str}")
    out_dir = out_dir.resolve()
    out_dir.mkdir(parents=True, exist_ok=False)
    source_before = source_snapshot(ROOT)

    print(f"=== Starting PHASE F Verification (Output: {out_dir}) ===")
    started_at = datetime.datetime.now(datetime.timezone.utc).isoformat()

    # Step 1: JVM Catalog Stress
    jvm_results = run_jvm_catalog_stress(out_dir)
    print(f"Catalog Stress Benchmark: {jvm_results['status']}")

    # Step 2: Build APKs
    build_ok = build_apks(out_dir)
    print(f"APK Build: {'PASS' if build_ok else 'FAIL'}")

    # Step 3: Emulator Device Lab
    device_results = {}
    if build_ok:
        device_results = run_device_lab(out_dir, memory_mb=args.memory)
        print(f"Device Lab Result: {device_results.get('status', 'FAIL')}")
    else:
        device_results = {"status": "SKIPPED", "error": "Build failed"}

    # Consolidate Evidence
    source_after = source_snapshot(ROOT)
    source_changed = source_before["source_sha256"] != source_after["source_sha256"]
    overall_pass = (
        jvm_results.get("status") == "PASS" and
        build_ok and
        device_results.get("status") == "PASS" and
        not source_changed
    )

    consolidated = {
        "phase": "PHASE_F",
        "date": date_str,
        "started_at": started_at,
        "finished_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "status": "PASS" if overall_pass else "FAIL",
        "scope": "focused_stress_and_device_checks_only",
        "source_before": source_before,
        "source_after": source_after,
        "source_changed_during_run": source_changed,
        "jvm_catalog_stress": jvm_results,
        "apk_build": "PASS" if build_ok else "FAIL",
        "device_verification": device_results
    }

    result_file = out_dir / "result.json"
    result_file.write_text(json.dumps(consolidated, indent=2) + "\n")
    print(f"\n==========================================")
    print(f"PHASE F Overall Status: {consolidated['status']}")
    print(f"Machine-readable evidence: {result_file}")
    print(f"==========================================")

    return 0 if overall_pass else 1


if __name__ == "__main__":
    sys.exit(main())
