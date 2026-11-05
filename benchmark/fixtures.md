# Synthetic media fixtures

The embedded 60-second clip remains the performance benchmark input. Mobile lifecycle journeys
use `src/main/assets/synthetic-playback-300s.mp4` so UI waits and seek checks on slower emulators
cannot reach the end of the clip. Both clips are generated color frames, with no provider media
or audio. The additional asset exists only in the benchmark instrumentation APK.

Regenerate the 300-second, 160×90, 1 fps AVC fixture with:

```sh
ffmpeg -f lavfi -i color=c=blue:s=160x90:r=1 -t 300 -an -c:v libx264 \
  -profile:v baseline -pix_fmt yuv420p -g 10 -movflags +faststart \
  -map_metadata -1 src/main/assets/synthetic-playback-300s.mp4
```

## Seeded TV Baseline Profiles

`BaselineProfileGenerator.fixtureStartup`, `guideProfile`, `searchProfile`, `movieProfile` and
`seriesProfile` and `liveProfile` cover populated Home, Live/inline/fullscreen, Guide, Search, grid paging, Detail/seasons and local Media3
playback. They require the isolated `com.idealplayer.app.r5benchmark` target and explicitly passed
instrumentation argument `targetPackage=com.idealplayer.app.r5benchmark`. The existing launcher
and focus generators remain available without destructive fixture setup.

Build the isolated profile target and instrumentation APK with:

```sh
./gradlew :app:assembleNonMinifiedRelease :benchmark:assembleNonMinifiedRelease \
  -PidealplayerBenchmarkApplicationIdSuffix=.r5benchmark
```

Install both APKs only on an empty disposable lab image. Run the six named methods on an API 33+
TV image using an explicit ADB serial; API 31 non-root TV images can install profiles but cannot
generate them. `PROFILE_SETUP` clears only the isolated target's synthetic database. Its receiver
is protected by `android.permission.DUMP` and exists only in benchmark/profile-generation
variants; it is absent from the production release.

The fixture uses 180 local channels, generated EPG, 1,020 movies, 1,020 series, 16 history records,
and four synthetic episodes with local metadata/artwork. No provider account or real content is
needed. Text-only JSON/XML diagnostics are used by `AuditTvDeviceTest`; profile collection also
checks these functional contracts. Each journey keeps its process alive until the collection
rule flushes ART profiles, and fixture-package rules are filtered out.

Keep startup collection separate from post-startup journeys. Review and merge generated rules
without discarding existing user rules. `ProfileStartupBenchmark` compares five cold launches
under `CompilationMode.None` and `Partial(Require)` with the same fixture. Freeze application code,
harness, image, device settings and protocol for before/after comparisons; collect without a
concurrent Gradle build. Emulator timings establish local diagnostics, not physical-TV speed or
GPU/jank certification. Package 13's report records the actual samples and coverage.

## Physical-device diagnostics

Package 14 uses the same isolated R5 target on explicitly selected, authorized physical
devices, after confirming that namespace contains no user data. Never seed or install over
the normal release/debug packages. Record device model, ABI, GPU, display overrides,
animation/rotation settings and thermal state before and after each cohort. Restore exact
settings, including absent keys; never reset a user's `wm size` or density override.

`FrameDiagnosticsTest.activeScreens` accepts an optional `measurementTag` (lowercase letters,
digits and underscores, up to 40 characters) to separate physical evidence and Perfetto
sessions from older emulator output. `MobileFrameDiagnosticsTest.homeAndCatalogFrames`
requires this tag and measures native phone swipes plus an idle control, without changing
display settings. These PASS results mean capture/navigation completed, not a performance
target passed. Both use local synthetic content and text-only diagnostics.

Query Perfetto producers first, including vendor-suffixed GPU source names. Missing GPU
stage/counter producers prevent shader attribution. Check unresolved FrameTimeline slices
and parser statistics as well as data-loss statistics; resolved subsets are not full-window
percentiles. Keep UI frame metrics separate from SurfaceView video/first-frame proof.

`gfxinfo` uses MONOTONIC timestamps while instrumentation records BOOTTIME. For a physical
device that has suspended, obtain BOOTTIME minus MONOTONIC from each trace's `clock_snapshot`
and pass that offset to `scripts/analyze_frame_diagnostics.py --monotonic-offset-ns` (or
`analyze(..., monotonic_offset_ns=...)`). Check offset drift across the capture. The default
zero offset preserves the awake emulator protocol. Never infer this difference from wall time.
When `CommandSubmissionCompleted` is present, GPU duration starts there (Android 14/16
FrameMetrics), rather than at the legacy `SwapBuffers` milestone. Invalid new timestamps are
rejected instead of falling back to the older formula.

Run physical startup old/new/new/old with a fixed harness and application code, five cold
launches per compilation mode/cohort, and no concurrent Gradle build. Do not run the mobile
tablet-resize tests on a phone with user display overrides: their emulator cleanup resets
WM size. Physical fullscreen rotation/PiP/lock/seek tests are selected separately.

## Observer controls and thread attribution (package 15)

`FrameDiagnosticsTest` also accepts `traceMode=none|minimal|full` (default `full`) and
`measurementScenes`, a comma-separated subset of its existing scene names. `none` captures
gfx/CPU diagnostics without Perfetto; `minimal` retains scheduler/process/FrameTimeline and
GPU-source requests without the full mode's gfx/view/wm/am/input atrace categories. A capture
PASS confirms completion and focus assertions. It does not confirm a frame-time target.

Record per-window main/RenderThread `/proc` CPU counters as well as gfx and scheduler data.
Read the device's `CLK_TCK`; do not assume its CPU ticks are nanoseconds. Compare fixed APKs
with a fixed harness and compilation mode in old/new/new/old order, without tracing for the
primary comparison. Full tracing can add enough CPU overhead to change the workload. Keep
the initial warm-up drift, retained FrameStats row limits and actual input durations visible.

For `traceMode=none` with only `measurementScenes=live_dpad`, `prepareForShell=true` prepares
and verifies first-channel focus, then ends instrumentation while leaving the target open.
An external, owned shell script can reset gfx counters and inject a known native key sequence.
Capture gfx and CPU counters before reconnecting UI automation; validate the final focus after
the window. Include an asymmetric final step so an ignored sequence cannot pass at the initial
focus. Preserve user accessibility services and SurfaceFlinger/HWUI properties throughout.
This secondary control has different command/injection overhead and must not be pooled with
the instrumentation input series or described as physical IR/BT remote validation.

## Card-layer ablation and interval validation (package 16)

Trace the current callers before disabling a draw operation: the old `ContentPosterCard`
has no current app call sites, while Home landscape and movie cards use `A2ContentCard` and
`CardArtwork`. A2's shadow guard excludes the TV dimension profile. Diagnostic removals of
the artwork background or bottom overlay gradient change appearance and are not production
fixes. Freeze APKs/harness/compilation mode, restore source before capture, predeclare warm-up
exclusion, and compare each ablation twice between stock cohorts. Keep all formal samples.

Android 14 AOSP `FrameInfo.cpp` names Interval/StartTime in the reverse order to
`FrameInfo.h`'s indexes. Validate raw values before treating `FrameInterval` as a duration.
The frame parser repairs only a recognizable timestamp plus plausible 1 ms–1 s duration
pair, reports repair counts, and leaves raw evidence intact. Correctly named or ambiguous
fields are not swapped. GPU/total durations use other fields and remain unchanged.
Use each frame's recorded deadline; do not substitute a fixed 16.7 ms deadline or infer
shader causality from GPU completion timing alone. Distinguish late submission from
on-time submission followed by late GPU completion, using retained samples only.
