#!/usr/bin/env python3
"""Reproduce the instrumentation-only silent video with two text/audio tracks (requires ffmpeg)."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
output = root / "app/src/androidTest/assets/caption-fixture.mkv"
output.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory() as directory:
    work = Path(directory)
    # Repeat short cues instead of using one cue spanning the entire asset. LibVLC does not
    # re-emit a long cue whose start time lies before a runtime seek; repeated cues exercise
    # language switching while keeping a caption visible on both sides of a decoder refresh.
    for language, text in [("tr", "TURKCE ALTYAZI"), ("en", "ENGLISH CAPTION")]:
        cues = []
        for number, start in enumerate(range(0, 180, 3), start=1):
            end = min(start + 2.8, 180)
            def timestamp(seconds):
                minutes, remainder = divmod(float(seconds), 60)
                minutes = int(minutes)
                whole = int(remainder)
                millis = int(round((remainder - whole) * 1000))
                if millis == 1000:
                    whole += 1
                    millis = 0
                return f"00:{minutes:02d}:{whole:02d},{millis:03d}"
            cues.append(f"{number}\n{timestamp(start + 0.1)} --> {timestamp(end)}\n{text}\n")
        (work / f"{language}.srt").write_text("\n".join(cues), encoding="utf-8")
    subprocess.run([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
        "-f", "lavfi", "-i", "color=c=0x203040:s=640x360:r=24:d=180",
        "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
        "-i", str(work / "tr.srt"), "-i", str(work / "en.srt"),
        "-map", "0:v", "-map", "1:a", "-map", "1:a", "-map", "2:s", "-map", "3:s",
        "-c:v", "libx264", "-preset", "ultrafast", "-profile:v", "baseline", "-pix_fmt", "yuv420p",
        "-g", "24", "-threads", "2", "-c:a", "aac", "-b:a", "32k", "-c:s", "srt", "-t", "180",
        "-metadata:s:a:0", "language=eng", "-metadata:s:a:0", "title=English",
        "-metadata:s:a:1", "language=eng", "-metadata:s:a:1", "title=English Audio description",
        "-disposition:a:0", "default", "-disposition:a:1", "visual_impaired",
        "-metadata:s:s:0", "language=tur", "-metadata:s:s:0", "title=Turkish",
        "-metadata:s:s:1", "language=eng", "-metadata:s:s:1", "title=English",
        "-disposition:s:0", "default", "-disposition:s:1", "0", str(output)
    ], check=True)
print(output)
