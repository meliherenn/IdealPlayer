#!/usr/bin/env python3
"""Execute Phase F playback leak, memory breakdown, and low-RAM verification on a connected device/emulator."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time

SCRIPTS = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPTS))
from analyze_android_events import analyze as analyze_events


def get_adb(serial=None):
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/home/meliheeren/Android/Sdk")
    adb = str(sdk / "platform-tools/adb")
    prefix = [adb]
    if serial:
        prefix += ["-s", serial]
    return prefix


def run_cmd(cmd, check=True):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"Command failed ({r.returncode}): {' '.join(cmd)}\nStdout: {r.stdout}\nStderr: {r.stderr}")
    return r


def install_apks(adb_prefix):
    for folder in ['app/build/outputs/apk/debug', 'app/build/outputs/apk/androidTest/debug']:
        meta_path = Path(folder) / 'output-metadata.json'
        if not meta_path.exists():
            raise FileNotFoundError(f"Missing output metadata: {meta_path}")
        meta = json.loads(meta_path.read_text())
        apk = Path(folder) / meta['elements'][0]['outputFile']
        print(f"Installing {apk}...")
        run_cmd(adb_prefix + ['install', '-r', '-t', str(apk)])


def run_instrumentation_test(adb_prefix, test_class_method, log_path):
    cmd = adb_prefix + [
        'shell', 'am', 'instrument', '-w', '-r',
        '-e', 'class', test_class_method,
        'com.idealplayer.app.debug.test/androidx.test.runner.AndroidJUnitRunner'
    ]
    print(f"Running instrumentation test: {test_class_method}...")
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
    log_path.write_text(r.stdout)
    passed = "OK (1 test)" in r.stdout and "FAILURES!!!" not in r.stdout
    if not passed or r.returncode != 0:
        print(f"FAILED: {test_class_method}\n{r.stdout[-1500:]}")
        return False
    print(f"PASSED: {test_class_method}")
    return True


def parse_meminfo(raw_text):
    """Parse dumpsys meminfo output for Total PSS and memory breakdown."""
    data = {}
    total_pss_match = re.search(r"TOTAL PSS:\s+(\d+)", raw_text)
    if total_pss_match:
        data["total_pss_kb"] = int(total_pss_match.group(1))
    else:
        m = re.search(r"TOTAL\s+(\d+)", raw_text)
        data["total_pss_kb"] = int(m.group(1)) if m else None

    mappings = {
        "java_heap_kb": r"Java Heap:\s+(\d+)",
        "native_heap_kb": r"Native Heap:\s+(\d+)",
        "code_kb": r"Code:\s+(\d+)",
        "stack_kb": r"Stack:\s+(\d+)",
        "graphics_kb": r"Graphics:\s+(\d+)",
        "private_other_kb": r"Private Other:\s+(\d+)",
        "system_kb": r"System:\s+(\d+)",
        "total_swap_kb": r"TOTAL SWAP(?: PSS| \(KB\))?:\s+(\d+)"
    }
    for key, pattern in mappings.items():
        match = re.search(pattern, raw_text)
        data[key] = int(match.group(1)) if match else None
    return data


def measure_startup(adb_prefix, out_dir, pkg="com.idealplayer.app.debug", iterations=5):
    cold_samples = []
    warm_samples = []
    activity = f"{pkg}/com.idealplayer.app.TvMainActivity"

    print("Measuring Cold Startup (5 iterations)...")
    for i in range(iterations):
        run_cmd(adb_prefix + ['shell', 'am', 'force-stop', pkg])
        time.sleep(2)
        out = run_cmd(adb_prefix + ['shell', 'am', 'start', '-W', '-n', activity]).stdout
        (out_dir / f"startup_cold_{i+1}.txt").write_text(out)
        m = re.search(r"TotalTime:\s*(\d+)", out)
        if m:
            val = int(m.group(1))
            cold_samples.append(val)
            print(f"  Cold #{i+1}: {val} ms")
        time.sleep(1)

    print("Measuring Warm Startup (5 iterations)...")
    for i in range(iterations):
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '3'])  # HOME
        time.sleep(1.5)
        out = run_cmd(adb_prefix + ['shell', 'am', 'start', '-W', '-n', activity]).stdout
        (out_dir / f"startup_warm_{i+1}.txt").write_text(out)
        m = re.search(r"TotalTime:\s*(\d+)", out)
        if m:
            val = int(m.group(1))
            warm_samples.append(val)
            print(f"  Warm #{i+1}: {val} ms")
        time.sleep(1)

    import statistics
    cold_median = int(statistics.median(cold_samples)) if cold_samples else None
    cold_peak = max(cold_samples) if cold_samples else None
    warm_median = int(statistics.median(warm_samples)) if warm_samples else None
    warm_peak = max(warm_samples) if warm_samples else None
    cold_complete = len(cold_samples) == iterations and iterations > 0
    warm_complete = len(warm_samples) == iterations and iterations > 0

    startup_data = {
        "cold": {
            "samples_ms": cold_samples,
            "median_ms": cold_median,
            "peak_ms": cold_peak,
            "budget_ms_physical": 2500,
            "budget_ms_emulator": 5000,
            "samples_complete": cold_complete,
            "pass_emulator_budget": cold_complete and cold_median < 5000,
            "pass_physical_budget": cold_complete and cold_median < 2500
        },
        "warm": {
            "samples_ms": warm_samples,
            "median_ms": warm_median,
            "peak_ms": warm_peak,
            "budget_ms": 1500,
            "samples_complete": warm_complete,
            "pass_budget": warm_complete and warm_median < 1500
        }
    }
    (out_dir / "startup_benchmark.json").write_text(json.dumps(startup_data, indent=2))
    return startup_data


def parse_gfxinfo(raw_text):
    data = {}
    m_total = re.search(r"Total frames rendered:\s*(\d+)", raw_text)
    if m_total:
        data["total_frames"] = int(m_total.group(1))

    m_janky = re.search(r"Janky frames:\s*(\d+)\s*\(([\d\.]+)%\)", raw_text)
    if m_janky:
        data["janky_frames"] = int(m_janky.group(1))
        data["jank_percentage"] = float(m_janky.group(2))

    p_mappings = {
        "p50_ms": r"50th percentile:\s*(\d+)ms",
        "p90_ms": r"90th percentile:\s*(\d+)ms",
        "p95_ms": r"95th percentile:\s*(\d+)ms",
        "p99_ms": r"99th percentile:\s*(\d+)ms",
        "missed_vsync": r"Number Missed Vsync:\s*(\d+)",
        "slow_ui_thread": r"Number Slow UI thread:\s*(\d+)",
        "slow_bitmap_uploads": r"Number Slow bitmap uploads:\s*(\d+)",
        "slow_draw": r"Number Slow issue draw commands:\s*(\d+)"
    }
    for key, pattern in p_mappings.items():
        match = re.search(pattern, raw_text, re.IGNORECASE)
        data[key] = int(match.group(1)) if match else 0

    return data


def run_multi_screen_frame_benchmark(adb_prefix, out_dir):
    pkg = "com.idealplayer.app.debug"
    activity = f"{pkg}/com.idealplayer.app.TvMainActivity"
    print("Executing Multi-Screen Frame & Jank Benchmark (Home, Live TV, Movies, Series, Search, TV Guide)...")
    run_cmd(adb_prefix + ['shell', 'am', 'force-stop', pkg])
    time.sleep(2)

    # Launch app
    run_cmd(adb_prefix + ['shell', 'am', 'start', '-W', '-n', activity])
    time.sleep(4)

    # Reset gfxinfo
    run_cmd(adb_prefix + ['shell', 'dumpsys', 'gfxinfo', pkg, 'reset'])

    # 1. Home rail navigation & scrolling
    for _ in range(4):
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '22'])  # DPAD_RIGHT
        time.sleep(0.3)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '20'])  # DPAD_DOWN
        time.sleep(0.3)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '21'])  # DPAD_LEFT
        time.sleep(0.3)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '19'])  # DPAD_UP
        time.sleep(0.3)

    # 2. Open drawer and navigate between screens
    # Open drawer (press left repeatedly)
    for _ in range(6):
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '21'])  # DPAD_LEFT
        time.sleep(0.1)

    # Down to items (Live TV, Movies, Series, Guide, Search)
    for _ in range(5):
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '20'])  # DPAD_DOWN
        time.sleep(0.3)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '23'])  # DPAD_CENTER
        time.sleep(1.0)
        # Scroll screen content
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '20'])  # DPAD_DOWN
        time.sleep(0.3)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '19'])  # DPAD_UP
        time.sleep(0.3)
        # Re-open drawer
        for _ in range(5):
            run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '21'])
            time.sleep(0.1)

    # Capture gfxinfo
    gfx_raw = run_cmd(adb_prefix + ['shell', 'dumpsys', 'gfxinfo', pkg]).stdout
    (out_dir / "gfxinfo.txt").write_text(gfx_raw)
    parsed = parse_gfxinfo(gfx_raw)
    (out_dir / "frame_benchmark.json").write_text(json.dumps(parsed, indent=2))
    print(f"Frame Benchmark: Total frames={parsed.get('total_frames', 0)}, "
          f"Janky frames={parsed.get('janky_frames', 0)} ({parsed.get('jank_percentage', 0.0)}%), "
          f"p90={parsed.get('p90_ms', 0)}ms, p95={parsed.get('p95_ms', 0)}ms")
    return parsed


def run_low_ram_journey(adb_prefix, out_dir):
    """Capture a launch/Home memory sample; the populated playback journey is still missing."""
    pkg = "com.idealplayer.app.debug"
    print("Executing Low-RAM TV Journey...")
    run_cmd(adb_prefix + ['shell', 'am', 'force-stop', pkg])
    time.sleep(2)

    # Launch app
    run_cmd(adb_prefix + ['shell', 'am', 'start', '-W', '-n', f"{pkg}/com.idealplayer.app.TvMainActivity"])
    time.sleep(5)

    # Perform navigation keyevents (D-pad right, down, up)
    for _ in range(3):
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '22'])  # DPAD_RIGHT
        time.sleep(0.5)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '20'])  # DPAD_DOWN
        time.sleep(0.5)
        run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '19'])  # DPAD_UP
        time.sleep(0.5)

    # Return home and settle
    run_cmd(adb_prefix + ['shell', 'input', 'keyevent', '3'])  # HOME
    time.sleep(5)

    meminfo_raw = run_cmd(adb_prefix + ['shell', 'dumpsys', 'meminfo', pkg]).stdout
    (out_dir / "low_ram_meminfo.txt").write_text(meminfo_raw)
    parsed = parse_meminfo(meminfo_raw)
    pss = parsed["total_pss_kb"]
    parsed["pass_280mb_budget"] = pss is not None and 0 < pss < (280 * 1024)
    parsed["journey_complete"] = False
    parsed["classification"] = "INCOMPLETE_JOURNEY"
    parsed["missing_steps"] = ["populated_catalog", "guide", "confirmed_playback", "zap", "player_exit", "repeat_playback"]
    print(f"Low-RAM launch/Home sample PSS: {pss} KB; full journey remains incomplete")
    return parsed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--serial")
    args = parser.parse_args()

    serial = args.serial or os.environ.get("ANDROID_SERIAL")
    adb_prefix = get_adb(serial)
    out_dir = args.out.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    results = {
        "status": "RUNNING",
        "started_at": time.time(),
        "device_serial": serial,
        "media3_10_cycle_passed": False,
        "vlc_10_cycle_passed": False,
        "low_ram_passed": False,
        "startup_passed": False
    }

    try:
        install_apks(adb_prefix)

        # 1. Media3 10-Cycle Playback Leak Test
        media3_ok = run_instrumentation_test(
            adb_prefix,
            'com.idealplayer.app.core.player.PlaybackLeakCycleTest#media3TenCyclePlaybackLeakAndPeakMemory',
            out_dir / 'media3_leak_test.log'
        )
        results["media3_10_cycle_passed"] = media3_ok

        # 2. LibVLC 10-Cycle Playback Leak Test
        vlc_ok = run_instrumentation_test(
            adb_prefix,
            'com.idealplayer.app.core.player.PlaybackLeakCycleTest#vlcTenCyclePlaybackLeakAndPeakMemory',
            out_dir / 'vlc_leak_test.log'
        )
        results["vlc_10_cycle_passed"] = vlc_ok

        # Pull report JSONs from device
        device_data_dir = "/sdcard/Android/data/com.idealplayer.app.debug/files/phase-f"
        pull_res = run_cmd(adb_prefix + ['pull', device_data_dir, str(out_dir)], check=False)
        print(f"Pulled reports from device: {pull_res.stdout.strip()}")

        # 3. Startup Benchmark (Cold & Warm)
        startup_data = measure_startup(adb_prefix, out_dir)
        results["startup"] = startup_data
        results["startup_passed"] = startup_data["cold"]["pass_emulator_budget"] and startup_data["warm"]["pass_budget"]

        # 4. Multi-screen Frame & Jank Benchmark
        frame_data = run_multi_screen_frame_benchmark(adb_prefix, out_dir)
        results["frame_stats"] = frame_data

        # 5. Low-RAM TV Journey
        low_ram_data = run_low_ram_journey(adb_prefix, out_dir)
        results["low_ram"] = low_ram_data
        results["low_ram_passed"] = (
            low_ram_data.get("pass_280mb_budget", False) and
            low_ram_data.get("journey_complete", False)
        )

        # 6. Crash & ANR Analysis
        events_log = out_dir / "events.log"
        events_raw = run_cmd(adb_prefix + ['shell', 'logcat', '-b', 'events', '-d']).stdout
        events_log.write_text(events_raw)
        event_analysis = analyze_events(events_log, "com.idealplayer.app")
        results["event_analysis"] = event_analysis
        (out_dir / "events_analysis.json").write_text(json.dumps(event_analysis, indent=2))

        all_passed = (
            media3_ok and vlc_ok and
            results["low_ram_passed"] and
            results["startup_passed"] and
            event_analysis.get("target_anr_count", 0) == 0 and
            event_analysis.get("target_crash_count", 0) == 0
        )
        results["status"] = "PASS" if all_passed else "FAIL"

    except Exception as e:
        results["status"] = "FAIL"
        results["error"] = str(e)
        print(f"Error during Phase F device execution: {e}", file=sys.stderr)

    finally:
        results["completed_at"] = time.time()
        results["duration_seconds"] = round(results["completed_at"] - results["started_at"], 2)
        (out_dir / "device_run_summary.json").write_text(json.dumps(results, indent=2))
        print(f"Device Run Summary written to: {out_dir / 'device_run_summary.json'}")

    return 0 if results["status"] == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
