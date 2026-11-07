#!/usr/bin/env python3
"""Read numeric gfxinfo evidence without treating histogram overflow as GPU time.

FrameStats is a bounded ring buffer. Full-window counters and its retained samples
are reported separately; Perfetto FrameTimeline is the full-window timing source.
"""
import argparse
import csv
import json
import math
import re
from pathlib import Path

MAX_TIMESTAMP = (1 << 63) - 1


def percentile(values, fraction):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[max(0, math.ceil(len(ordered) * fraction) - 1)]


def parse_rows(text):
    header = None
    rows = []
    seen = set()
    for line in text.splitlines():
        if line.startswith("Flags,"):
            header = line.rstrip(",").split(",")
            continue
        if header is None or not re.match(r"^\d+,", line):
            continue
        fields = next(csv.reader([line.rstrip(",")]))
        if len(fields) != len(header):
            continue
        try:
            row = dict(zip(header, map(int, fields)))
        except ValueError:
            continue
        # Android 14 FrameInfoNames lists Interval/StartTime in the opposite
        # order to FrameInfoIndex (AOSP android-14.0.0_r1 FrameInfo.cpp/.h).
        # Repair only the recognizable timestamp/duration pair; retain raw dumps.
        interval = row.get("FrameInterval", 0)
        start = row.get("FrameStartTime", 0)
        intended = row.get("IntendedVsync", 0)
        if 1_000_000 <= start <= 1_000_000_000 < intended <= interval < MAX_TIMESTAMP:
            row["FrameInterval"], row["FrameStartTime"] = start, interval
            row["FrameIntervalHeaderCorrected"] = 1
        identity = tuple(row.get(k) for k in ("FrameTimelineVsyncId", "IntendedVsync", "FrameCompleted"))
        if identity not in seen:
            seen.add(identity)
            rows.append(row)
    return rows


def analyze(text, start_ns, end_ns, monotonic_offset_ns=0):
    if end_ns <= start_ns:
        raise ValueError("Positive measurement window required")
    duration_s = (end_ns - start_ns) / 1e9
    # elapsedRealtime is BOOTTIME; gfxinfo IntendedVsync is MONOTONIC.
    # Physical devices can have accumulated suspend time. The caller obtains
    # BOOTTIME - MONOTONIC from this trace's clock_snapshot, never wall time.
    window_start_ns = start_ns - monotonic_offset_ns
    window_end_ns = end_ns - monotonic_offset_ns
    rows = parse_rows(text)
    windowed = [r for r in rows if window_start_ns <= r.get("IntendedVsync", -1) < window_end_ns]
    valid = [r for r in windowed if r.get("Flags") == 0 and
             0 < r.get("IntendedVsync", 0) < r.get("FrameCompleted", 0) < MAX_TIMESTAMP]
    def gpu_start(row):
        # Android 14/16 FrameMetrics uses command submission completion. Older
        # dumps (including our API 31 lab) expose only SwapBuffers. A present
        # but invalid new timestamp must not silently fall back to the old one.
        return row.get("CommandSubmissionCompleted", row.get("SwapBuffers", 0))

    gpu = [r for r in valid if 0 < gpu_start(r) <= r.get("GpuCompleted", 0) < MAX_TIMESTAMP]
    total_times = [(r["FrameCompleted"] - r["IntendedVsync"]) / 1e6 for r in valid]
    gpu_times = [(r["GpuCompleted"] - gpu_start(r)) / 1e6 for r in gpu]
    intervals = [r["FrameInterval"] / 1e6 for r in valid
                 if 1_000_000 <= r.get("FrameInterval", 0) <= 1_000_000_000]

    def first(pattern):
        match = re.search(pattern, text, re.MULTILINE)
        return int(match.group(1)) if match else None

    total = first(r"^Total frames rendered: (\d+)")
    histogram = re.search(r"^GPU HISTOGRAM: (.*)$", text, re.MULTILINE)
    gpu_histogram = {int(k): int(v) for k, v in re.findall(r"(\d+)ms=(\d+)", histogram.group(1))} if histogram else {}
    full_fps = total / duration_s if total is not None else None
    return {
        "elapsed_s": duration_s,
        "boottime_minus_monotonic_ns": monotonic_offset_ns,
        "full_window_rendered_frames": total,
        "full_window_approx_fps": full_fps,
        "active_load_eligible": full_fps is not None and full_fps >= 5,
        "janky_frames": first(r"^Janky frames: (\d+)"),
        "legacy_janky_frames": first(r"^Janky frames \(legacy\): (\d+)"),
        "summary_ms": {f"p{n}": first(rf"^{n}(?:th|st|nd|rd) percentile: (\d+)ms") if total else None for n in (50, 90, 99)},
        "slow_ui_thread": first(r"^Number Slow UI thread: (\d+)"),
        "slow_issue_draw": first(r"^Number Slow issue draw commands: (\d+)"),
        "slow_bitmap_uploads": first(r"^Number Slow bitmap uploads: (\d+)"),
        "frame_stats_retained_rows": len(rows),
        "frame_stats_window_rows": len(windowed),
        "frame_stats_window_flags": {
            flag: sum(r.get("Flags") == flag for r in windowed)
            for flag in sorted({r.get("Flags") for r in windowed})
        },
        "frame_stats_valid_rows": len(valid),
        "frame_stats_interval_header_repairs": sum(r.get("FrameIntervalHeaderCorrected", 0) for r in valid),
        "frame_stats_frame_interval_ms": {f"p{n}": percentile(intervals, n / 100) for n in (50, 90, 99)},
        "frame_stats_flagged_or_invalid_rows": len(windowed) - len(valid),
        "frame_stats_total_ms": {f"p{p}": percentile(total_times, p / 100) for p in (50, 90, 99)},
        "frame_stats_reported_gpu_valid_rows": len(gpu),
        "frame_stats_reported_gpu_invalid_rows": len(valid) - len(gpu),
        "frame_stats_reported_gpu_start_fields": {
            key: sum(("CommandSubmissionCompleted" in r) == (key == "CommandSubmissionCompleted") for r in gpu)
            for key in ("CommandSubmissionCompleted", "SwapBuffers")
        },
        "frame_stats_reported_gpu_ms": {f"p{p}": percentile(gpu_times, p / 100) for p in (50, 90, 99)},
        "gpu_histogram_censored_count": gpu_histogram.get(4950, 0),
        "gpu_histogram_censored_lower_bound_ms": 25,
        "gpu_histogram": gpu_histogram,
        "notes": [
            "FrameStats percentiles use retained, unflagged rows inside the window, not every rendered frame.",
            "In AOSP Android 12, GPU 4950ms labels the >=25ms catch-all bucket, not a measured 4950ms duration or automatically missing data.",
            "Reported GPU timestamps do not identify shader or render-stage cost; vendor counters/stages or a controlled experiment are needed.",
            "Recognizable Android 14 FrameInterval/FrameStartTime header swaps are corrected in parsed rows; raw dumps remain unchanged and repair counts are reported.",
        ],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Pulled frame-diagnostics directory")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--monotonic-offset-ns", type=int, default=0,
                        help="BOOTTIME - MONOTONIC from this capture's clock_snapshot; default assumes no suspend")
    args = parser.parse_args()
    data = json.loads((args.directory / "result.json").read_text())
    reports = []
    for item in data["cases"]:
        report = analyze((args.directory / f"{item['name']}-gfx.txt").read_text(),
                         item["start_elapsed_ns"], item["end_elapsed_ns"], args.monotonic_offset_ns)
        report.update(name=item["name"], idle_control=item["idle_control"],
                      focus_samples=len(item["observations"]),
                      distinct_focus_samples=len({s["focus"] for s in item["observations"]}))
        if item["idle_control"]:
            report["active_load_eligible"] = False
        reports.append(report)
    args.out.write_text(json.dumps({"status": data["status"], "cases": reports}, indent=2) + "\n")


if __name__ == "__main__":
    main()
