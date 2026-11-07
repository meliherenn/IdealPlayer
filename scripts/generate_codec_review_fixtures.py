#!/usr/bin/env python3
"""Generate owned color/tone samples for the native decoder comparison (requires ffmpeg)."""
import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1] / "app/src/androidTest/assets/codec-review"
root.mkdir(parents=True, exist_ok=True)
cases = []
for name, encoder, extension in [
    ("aac", "aac", "mkv"), ("ac3", "ac3", "mkv"), ("eac3", "eac3", "mkv"),
    ("dts", "dca", "mkv"), ("truehd", "truehd", "mkv"), ("flac", "flac", "mkv"),
    ("alac", "alac", "m4a"), ("m4a_aac", "aac", "m4a"),
    ("mp3", "libmp3lame", "mkv"), ("opus", "libopus", "mkv"),
    ("pcm_mulaw", "pcm_mulaw", "mkv"), ("pcm_alaw", "pcm_alaw", "mkv"),
]:
    filename = f"{name}.{extension}"
    command = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
               "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=15"]
    if extension == "mkv":
        command += ["-f", "lavfi", "-i", "color=c=0x203040:s=160x96:r=12:d=15",
                    "-map", "1:v", "-map", "0:a", "-c:v", "libx264", "-preset", "ultrafast",
                    "-profile:v", "baseline", "-pix_fmt", "yuv420p", "-g", "12"]
    command += ["-c:a", encoder, "-ac", "2", "-strict", "-2", "-threads", "1", "-t", "15", str(root / filename)]
    subprocess.run(command, check=True)
    cases.append({"name": name, "file": filename})
for name, encoder in [("hls_aac", "aac"), ("hls_ac3", "ac3")]:
    directory = root / name
    directory.mkdir(exist_ok=True)
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
                    "-i", str(root / ("aac.mkv" if encoder == "aac" else "ac3.mkv")),
                    "-c", "copy", "-f", "hls", "-hls_time", "3", "-hls_list_size", "0",
                    "-hls_segment_filename", str(directory / "part%d.ts"), str(directory / "index.m3u8")], check=True)
    cases.append({"name": name, "file": name + "/index.m3u8"})
(root / "cases.json").write_text(json.dumps(cases, indent=2) + "\n")
print(f"Generated {len(cases)} synthetic codec/stream cases in {root}")
