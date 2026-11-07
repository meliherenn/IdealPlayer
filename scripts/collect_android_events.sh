#!/usr/bin/env bash
# Called by the emulator job's EXIT trap, while its device is still available.
set -u

serial="${1:?Pass the emulator serial}"
output="${2:?Pass a new output directory}"
mkdir -p "$(dirname "$output")" || exit 1
mkdir "$output" || exit 1
diagnostics_status=0
logcat_status=0
lastanr_status=0
analysis_status=0
adb -s "$serial" logcat -d -v threadtime -b events -s am_anr am_crash \
  > "$output/android-events.log" 2> "$output/logcat-error.txt" || logcat_status=$?
adb -s "$serial" shell dumpsys activity lastanr \
  > "$output/lastanr.txt" 2> "$output/lastanr-error.txt" || lastanr_status=$?
python3 scripts/analyze_android_events.py \
  --input "$output/android-events.log" --package com.idealplayer.app \
  --output "$output/android-events-summary.json" || analysis_status=$?
if (( logcat_status != 0 || lastanr_status != 0 || analysis_status != 0 )); then
  diagnostics_status=1
fi
# Preserve collection failure independently from an empty/no-target-events summary.
printf '{"logcat_exit_code":%s,"lastanr_exit_code":%s,"analysis_exit_code":%s,"diagnostics_exit_code":%s}\n' \
  "$logcat_status" "$lastanr_status" "$analysis_status" "$diagnostics_status" \
  > "$output/collection-status.json" || exit 1
exit "$diagnostics_status"
