#!/usr/bin/env python3
"""Generate owned SDR video/tone samples; no provider media or external downloads.

These exercise decoder selection and output, not HDR, high-bitrate performance or
passthrough. Run NativeCodecCompatibilityTest with codecFixtureDirectory=hardware-review
and preferHardwareVideo=true; verify the actual selected decoder in device diagnostics.
"""
import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1] / "app/src/androidTest/assets/hardware-review"
root.mkdir(parents=True, exist_ok=True)
cases = []
for name, encoder, options in [
    ("avc", "libx264", ["-preset", "ultrafast"]),
    ("hevc", "libx265", ["-preset", "ultrafast", "-x265-params", "pools=1:frame-threads=1:log-level=error"]),
    ("av1", "libaom-av1", ["-cpu-used", "8", "-row-mt", "1", "-crf", "45"]),
    ("mpeg2", "mpeg2video", ["-q:v", "6"]),
]:
    filename = f"{name}.mkv"
    subprocess.run([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
        "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=25",
        "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
        "-c:v", encoder, *options, "-pix_fmt", "yuv420p", "-threads", "2",
        "-c:a", "aac", "-ac", "2", "-t", "12", str(root / filename),
    ], check=True)
    cases.append({"name": name, "file": filename})
(root / "cases.json").write_text(json.dumps(cases, indent=2) + "\n")
print(f"Generated {len(cases)} owned 640x360 SDR fixtures")
