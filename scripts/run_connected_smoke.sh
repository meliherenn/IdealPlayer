#!/usr/bin/env bash
# One shell owns the entire run and its EXIT trap, including setup failures.
set -eu

family="${1:?Pass tv or mobile}"
api="${2:?Pass the expected API level}"
profile="${3:?Pass the emulator profile}"
case "$family" in tv|mobile) ;; *) echo 'Unknown device family' >&2; exit 2 ;; esac
case "$api" in 26|31|36) ;; *) echo 'Unknown matrix API level' >&2; exit 2 ;; esac
serial="${ANDROID_SERIAL:-$(adb get-serialno)}"

finish_runtime() {
  test_status=$?
  trap - EXIT
  diagnostics_status=0
  bash scripts/collect_android_events.sh "$serial" "build/verification/$family-runtime" || diagnostics_status=$?
  if (( test_status != 0 )); then exit "$test_status"; fi
  exit "$diagnostics_status"
}
trap finish_runtime EXIT

actual_api="$(adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')"
if [[ "$actual_api" != "$api" ]]; then
  echo 'Device API does not match the requested matrix cell' >&2
  exit 1
fi

# A failing stage must not hide the results of the stages after it; the run still fails at the end.
failed_stages=()
first_failure=0
stage() {
  local name="$1" status=0
  shift
  "$@" || status=$?
  if (( status != 0 )); then
    failed_stages+=("$name")
    if (( first_failure == 0 )); then first_failure=$status; fi
  fi
}

gradle=(./gradlew --max-workers=2 --no-parallel --stacktrace)
stage debug python3 scripts/verification.py --out "build/verification/$family-debug" --variant debug \
  --skip-policy scripts/ci_skip_policy.json --skip-profile "$family-smoke" \
  --fixture compose-and-room --serial "$serial" \
  --junit 'app/build/outputs/androidTest-results/connected/debug/*.xml' \
  --artifact 'app/build/outputs/apk/debug/*.apk' \
  --retain 'app/build/outputs/connected_android_test_additional_output/**' \
  -- "${gradle[@]}" :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.requireSoftwareAudioSupport=true \
  -Pandroid.testInstrumentationRunnerArguments.notClass=com.idealplayer.app.core.player.PlaybackLeakCycleTest --rerun

# Retain every ten-cycle/PSS/thread/fd assertion, each in a fresh test process.
for engine in media3 vlc; do
  stage "memory-$engine" python3 scripts/verification.py --out "build/verification/$family-memory-$engine" --variant debug \
    --fixture localhost-caption-mkv-ten-cycles --serial "$serial" \
    --junit 'app/build/outputs/androidTest-results/connected/debug/*.xml' \
    --artifact 'app/build/outputs/apk/debug/*.apk' \
    --retain 'app/build/outputs/connected_android_test_additional_output/**' \
    -- "${gradle[@]}" :app:connectedDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=com.idealplayer.app.core.player.PlaybackLeakCycleTest#${engine}TenCyclePlaybackLeakAndPeakMemory" --rerun
done

benchmark_stage() {
  local name="$1" fixture="$2" selection="$3"
  shift 3
  stage "$name" python3 scripts/verification.py --out "build/verification/$family-$name" --variant benchmarkRelease \
    --fixture "$fixture" --serial "$serial" \
    --junit 'benchmark/build/outputs/androidTest-results/connected/benchmarkRelease/*.xml' \
    --artifact 'app/build/outputs/apk/benchmarkRelease/*.apk' \
    --retain 'benchmark/build/outputs/connected_android_test_additional_output/**' \
    -- "${gradle[@]}" :benchmark:connectedBenchmarkReleaseAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$selection" "$@" --rerun
}

if [[ "$family" == tv ]]; then
  benchmark_stage fixture localhost-mp4-v1 com.idealplayer.app.benchmark.FixtureDeviceTest
  selection='com.idealplayer.app.benchmark.PlaybackLifecycleDeviceTest'
  if [[ "$api" == 36 ]]; then
    selection="com.idealplayer.app.benchmark.TvMacrobenchmark#playerOpenFrames,com.idealplayer.app.benchmark.TvMacrobenchmark#liveChannelSwitchFrames,$selection"
  fi
  benchmark_stage playback localhost-mp4-v1 "$selection"
else
  benchmark_stage startup empty-startup-five-rotations com.idealplayer.app.benchmark.MobileStartupDeviceTest \
    -Pandroid.testInstrumentationRunnerArguments.startupPackage=com.idealplayer.app
  selection='com.idealplayer.app.benchmark.FixtureDeviceTest,com.idealplayer.app.benchmark.MobilePlaybackDeviceTest'
  if [[ "$profile" == pixel_tablet ]]; then
    selection='com.idealplayer.app.benchmark.MobilePlaybackDeviceTest#tabletResizeKeepsInlinePlayingMedia3,com.idealplayer.app.benchmark.MobilePlaybackDeviceTest#tabletResizeKeepsInlinePlayingVlc'
  fi
  benchmark_stage playback localhost-mp4-v1 "$selection"
fi

if (( ${#failed_stages[@]} > 0 )); then
  echo "Failed stages: ${failed_stages[*]}" >&2
  exit "$first_failure"
fi
