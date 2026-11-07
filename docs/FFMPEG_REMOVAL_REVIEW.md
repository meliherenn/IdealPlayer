# Jellyfin FFmpeg removal — functional review

Review date: 2026-09-30. **Owner decision: retain Jellyfin FFmpeg.** Removal was not accepted as
feature-equivalent. The dependency and audio renderer are restored; the exclusion policy is
withdrawn. The original experiment below is retained as historical evidence. Its "current" APK
and `current-codecs.json` refer to the platform-only removal experiment, not the restored build.
This is a debug/API 26 review, not release approval or a physical-device codec certification.

## Current follow-up — October 3, 2026

The manual VLC/M4A limitation below is corrected for the tested fixtures. A trace distinguished
successful audio output/initial confirmation from a native time counter stuck at 250 ms; the old
probe timed out and sampled the subsequently stopped state. Reducing cache duration and removing
the clock override did not fix the native counter. M4A now prefers VLC's already bundled avformat
demuxer, with normal module discovery as fallback. No codec dependency or feature was removed.

Added an AAC M4A control and real pause/resume/forward/backward seek assertions for both M4A
fixtures. The latest strict probe passes **42 cases across 14 fixtures**: Media3 11/14, forced VLC
14/14, automatic selection 14/14. TrueHD/G.711 still need VLC for these samples. CI now enables
strict supported-codec assertions and archives the codec JSON through AGP additional output.

The first expanded batch caught a late VLC buffering event overriding pause during caption
changes. Native opening/buffering/playing events now respect the latest play/pause intent, with
three regression tests. FFmpeg initialization also logs only exception type, avoiding raw error
payloads. Final results: **470 JVM tests, nine API 26 native/PIN tests, six mobile fixture/playback
tests**, both lint variants, and debug/test/release/benchmark builds pass. The previous failed
caption batch is retained, not discarded. Full physical/native security/license approval remains open.

Current debug APK SHA-256: `6c8f10290f9d236c53efe2d5c8d3ec0c2301fae89de95979ea385b0863236220`.
Evidence and retained artifact bytes: `build/phase-g-continuation-2026-10-03/`, especially
`artifact-manifest.json`, `native-final/result.json` and its retained `codec-review/result.json`.
The October 1 restoration and removal tables below are historical snapshots, superseded only
where this follow-up provides evidence. Runtime coverage here remains x86/API 26.

## Restoration follow-up — October 1, 2026

Jellyfin `1.9.0+1` and `FfmpegAudioRenderer` are restored with the release lock and exact native
ledger identity. The exclusion policy is withdrawn. GPL-3.0 text is bundled alongside existing
notices; this is not complete distribution clearance. No source publication or MIT license
replacement occurred.

The first restored run (`build/ffmpeg-restoration-review/native-tests.log`) failed the new strict
TrueHD automatic-recovery assertion and the paused Media3 caption-color assertion. Both failures
are retained. Native logs showed FFmpeg rejecting audio packets while video continued and the
app still reported confirmed playback. The FFmpeg adapter treats invalid packets as skipped
output instead of necessarily raising a player error.

`AudioOutputReadiness` now requires output from the current request before audio-bearing playback
is confirmed. Repeated discarded buffers without output over a three-second playing window
produce a decoder failure, allowing the existing configured VLC recovery. Pausing, buffering and
an audio track that has not supplied discarded buffers do not trigger that failure. Per-request
counter baselines and decoder identity keep previous output from confirming a new request.
The caption test now pauses during a visible synthetic cue; pausing in the fixture's cue gap
cannot demonstrate a paused color update.

**Verified restored debug APK:** `b9a7edb16490d9c37dc25692b2b9b1bdcf154b6434b08308e01eda3ef749938d`.
All **467 JVM tests** passed with zero failures/errors/skips, including seven new audio-readiness
cases. Nine native-policy tool tests passed. The final API 26 run passed **all eight instrumentation
tests**: the strict 39-probe codec matrix plus seven caption/resume/live-VOD/fallback tests.
No tests were disabled to obtain this result.

| Tested path | Confirmed decoded audio | Interpretation |
|---|---|---|
| Media3 with restored FFmpeg | 10/13 fixtures | AC3, EAC3, DTS, FLAC, ALAC and AC3-HLS coverage restored within Media3; AAC, MP3, Opus and AAC-HLS controls also pass. |
| Forced VLC | 12/13 fixtures | ALAC produces native audio buffers but remains unconfirmed in the app; this existing manual-engine limitation is still open. |
| Media3 with automatic VLC recovery | **13/13 fixtures** | TrueHD and the two G.711 samples recover through VLC; the other ten use Media3. |

The TrueHD sample now produces a decoder error after sustained discarded output, instead of
confirming silent video; automatic recovery plays it through VLC. Disabling fallback still
preserves the error. These are sampled fixture results, not a guarantee for every codec profile,
provider or physical device. The manual VLC/ALAC issue is not marked fixed. Full release native
license/security, corresponding-source delivery, physical-device and resource acceptance gates
remain open.

Evidence in `build/ffmpeg-restoration-review/`: `decoder-generation-build.log`,
`verified-native-tests.log`, `verified-codecs.json`, `verified-artifact-manifest.json`, and
`native-policy-tests.log`. The final APK contains `libffmpegJNI.so` for all four ABIs and the exact
bundled GPL-3.0 text. Only x86/API 26 runtime was tested here; ABI packaging is not runtime proof.
The previous failed restored run and the passing intermediate audio-readiness run remain separate.

Commands for the final source (the dependency lock was also resolved successfully):

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest \
  --max-workers=2 --no-parallel --console=plain
adb -s emulator-5580 shell am instrument -w -r -e requireSoftwareAudioSupport true \
  -e class com.idealplayer.app.core.player.NativeCodecCompatibilityTest,com.idealplayer.app.core.player.NativeCaptionPreferencesTest,com.idealplayer.app.core.player.NativeResumePlaybackTest,com.idealplayer.app.core.player.NativeFallbackPlaybackTest \
  com.idealplayer.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Upstream context: [FFmpeg decoder's handling of invalid/empty output](https://raw.githubusercontent.com/androidx/media/1.9.4/libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder.java)
and [Media3 decoder counters](https://developer.android.com/reference/androidx/media3/exoplayer/DecoderCounters).

## What actually depended on FFmpeg

| Location / path | Before removal | Current replacement and limitation |
|---|---|---|
| `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/gradle.lockfile` | `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | Direct dependency removed; the generic `media3-decoder` module is still needed by Media3. |
| `core/player/IdealPlayerRenderersFactory.kt::buildAudioRenderers` in the pre-removal source | Appended `FfmpegAudioRenderer` after platform audio renderers. This was the only direct production FFmpeg API call. | Media3 platform audio decoders. `setEnableDecoderFallback(true)` tries available platform decoders; it does not recreate the removed software codecs. |
| `core/player/ExoPlayerEngine.kt` | Instantiates that renderer factory; affected every Media3 playback request containing a codec needing the extension. | Unsupported primary tracks now produce an error before playback confirmation; this prevents silently accepting video without decodable audio. |
| `core/player/PlayerManager.kt` | Owned playback and optional whole-engine recovery. | May replace ExoPlayer with VLC. This changes the playback pipeline, not just its audio decoder; disabling fallback removes that recovery path. |
| `core/player/VlcPlayerEngine.kt` → bundled LibVLC | Independently uses native codec/demux/subtitle libraries, including its own FFmpeg build. | Still present. Removing Jellyfin does **not** remove all FFmpeg code from the application. Its license/security review remains open. |
| `scripts/generate_caption_fixture.py`, `scripts/generate_codec_review_fixtures.py`, `benchmark/fixtures.md` | Host-side synthetic test-media generation / reproduction instructions. | Not an application runtime dependency, transcoder or user-facing feature. Generated test assets contain only owned color/tone/text. |
| `scripts/native_review.json`, native inventory/review scripts and dependency documentation | Dependency provenance, exclusion and review records. | Compliance/build tooling only; historical Jellyfin evidence is retained and clearly separated from the current candidate. |

The retained exact upstream Jellyfin build enabled `flac`, `alac`, `pcm_mulaw`, `pcm_alaw`,
`mp3`, `aac`, `ac3`, `eac3`, `dca`, `mlp`, `truehd`. Its script disabled programs, avformat,
avdevice, avfilter, swscale and unrelated components. This AAR was an **audio decoder extension**,
not the FFmpeg command-line toolkit or a video-transcoding integration.

## Features requested for review

| Feature | Finding / test scope |
|---|---|
| Audio codec support | Measurable loss within Media3 on API 26; see the codec results below. A format's container support is distinct from availability of its audio decoder. |
| Video codec support | The removed renderer never decoded video. H.264 baseline synthetic video was exercised with the audio matrix. HEVC, AV1, VP9, MPEG-2, HDR/Dolby Vision and hardware decoding were not certified in this run. |
| Transcoding | No production transcoding pipeline, Media3 Transformer integration or FFmpeg process call exists in the audited source. No user-facing feature to run or compare; **N/A**, not a passed transcoding test. Playback decoding is not transcoding. |
| Remux | No production muxer/export/remux implementation found. Media3/VLC demux for playback remains; that does not implement file remux/export. **N/A** for application runtime testing. |
| Thumbnail / frame extraction | No production `MediaMetadataRetriever`, `getFrameAtTime` or FFmpeg frame-extraction call found. Posters are remote/provider/TMDB artwork loaded with Coil (`SharedComponents.kt`, `MetadataProvider.kt`). No removed thumbnail-generation feature; **N/A** runtime comparison. |
| Subtitles | Media3 track selection/SubtitleView and VLC SPU handling are independent of the removed audio extension. Both native caption tests passed: embedded Turkish/English SRT selection, off/on, rendered pixel checks, size/color changes, manual selection, pause/resume and retained VOD position. ASS/SSA styling, PGS, DVB, external subtitle files and all device-specific rendering differences remain untested. |
| Stream playback | Real engine reads through a loopback HTTP server, HTTP range requests and HLS MPEG-TS segments. Both delayed-input resume tests and all three live/VOD/error fallback tests passed. HLS files are finite playlists, not long-running sliding live windows. DASH, SmoothStreaming, RTSP, DRM and real provider streams were not tested here. |

VLC does not promise identical Media3 behavior: adaptive quality selection, live buffering,
subtitle rendering, audio output routing and the surface lifecycle differ. `VlcPlayerEngine`
currently reports `isAdaptiveStream=false` and an empty quality list. None of those differences
is repaired merely by enabling fallback. The existing live/VOD fallback checks establish only
the tested recovery/position behavior.

## Measured codec results — 78 probes

Each of 13 fixtures ran in forced Media3, forced VLC and automatic recovery modes on both APKs.

| Synthetic fixture | Historical Media3 + FFmpeg | Current Media3 | Current VLC | Current automatic recovery |
|---|---|---|---|---|
| aac | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed (EXOPLAYER) |
| ac3 | Decoded + confirmed | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| eac3 | Decoded + confirmed | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| dts | Decoded + confirmed | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| truehd | No audio output | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| flac | Decoded + confirmed | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| alac | Decoded + confirmed | No audio output | Audio output; unconfirmed | Audio output; unconfirmed (VLC) |
| mp3 | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed (EXOPLAYER) |
| opus | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed (EXOPLAYER) |
| pcm_mulaw | No audio output | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| pcm_alaw | No audio output | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |
| hls_aac | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed | Decoded + confirmed (EXOPLAYER) |
| hls_ac3 | Decoded + confirmed | No audio output | Decoded + confirmed | Decoded + confirmed (VLC) |

Current Media3 confirmed decoded audio in **4/13** fixtures; VLC and automatic recovery each
confirmed **12/13**. These are sampled codec/container combinations, not percentages of all
IPTV content. Both probe JUnit cases completed, but that does **not** make every table cell pass.
Raw data: `build/ffmpeg-removal-review/current-codecs.json` and `historical-codecs.json`;
logs of the same names end in `.log`. Native/APK hashes are in `artifact-manifest.json`.
All four ABI copies of `libvlc.so` and `libvlcjni.so` are byte-identical between these two APKs.

Observed regressions and non-equivalence:

1. **AC3, EAC3, DTS, FLAC and ALAC:** historical Media3 produced audio; the current Media3 route
   does not on this API 26 image. AC3-over-HLS shows the same difference. With automatic fallback
   off, these requests fail instead of retaining software decoding inside the selected engine.
   With fallback on, four codecs recover through VLC; this is a whole-engine switch.
2. **ALAC audio-only M4A is not fully recovered:** VLC produces audio buffers but does not reach
   the app's playback-confirmation condition before the 20-second limit. This also happens in
   the historical forced-VLC probe. Previously Media3's FFmpeg path handled this sample, including
   automatic mode; the new automatic path inherits the existing VLC confirmation limitation.
   Do not describe ALAC as working end-to-end merely because the native decoder emits audio.
3. **TrueHD and G.711 mu-law/A-law in these MKVs:** no Media3 audio output was measured in either
   APK. They are not demonstrated removal regressions. The old route could confirm video while
   audio output remained zero; the current unsupported-track guard initiates VLC recovery,
   which decoded all three examples. Their presence in an upstream decoder list is not proof
   that every extractor/container/profile combination works.
4. **AAC, MP3, Opus and AAC-HLS controls:** decoded and confirmed through all tested paths.
   Opus was not one of the enabled Jellyfin FFmpeg decoders; its working result is not evidence
   that the removed extension supplied it.

Unmeasured: MLP, DTS-HD, Atmos metadata, high-channel-count/downmix correctness, passthrough,
HDMI/Bluetooth routing, different sample rates/bit depths, all video profiles and newer API/device
hardware. No assertion of universal Media3/VLC codec equivalence is justified by this matrix.

## Reproduction and evidence

- Environment: owned, reused Pixel 2 API 26 Google APIs x86 emulator, serial `emulator-5580`,
  headless/software graphics. No personal device or real IPTV service used. Host JDK 21;
  this does not close the separate clean JDK 17 CI gate.
- Current debug APK SHA-256:
  `cabd550376e83c76fac551cada39c019067e08e95e0a188d68db360632cea739`.
  ZIP inspection found no standalone `libffmpegJNI.so`; LibVLC native libraries remain.
- Historical FFmpeg-containing APK SHA-256:
  `d054618daa007111102b1c088f271f16a26672b5d5859422b5fd02eb0600f948`.
  It predates recent teardown and unsupported-track guard changes. A comparison against it is
  historical corroboration, **not** a same-source single-variable A/B experiment.
- `NativeCodecCompatibilityTest` records actual Media3 rendered audio-buffer counters or VLC
  played audio-buffer counters, playback confirmation, fallback, position and HTTP requests.
  An audible-listening or bit-exact audio-quality claim is not made. Probe completion alone is
  not universal codec support: read each row, including timeout/unconfirmed status.
- Synthetic fixture identities/streams/hashes: `build/ffmpeg-removal-review/fixture-manifest.json`.
  Source generator: `scripts/generate_codec_review_fixtures.py`; assets: `app/src/androidTest/assets/codec-review/`.
- 24 focused JVM tests passed: decoder support (5), manager races (13), Exo release boundary (3),
  VLC release boundary (3). Debug app and instrumentation APK builds passed.
- Seven native caption/resume/fallback tests passed (`current-playback.log`). System audio
  description preference assertions are API 33+ only and were not exercised on this API 26 run.
- Initial build failed on `ExoReleaseBoundaryTest` calling nonexistent `setPlayerView`; corrected
  to `attachPlayerView`, then the same focused build/test command passed. Initial diagnostic run
  stopped on the ALAC/VLC timeout because Compose's timeout is an assertion rather than an
  `Exception`. The probe now records bounded wait expiry as data; the failure is retained in
  `initial-codecs.log` and is not erased by the later completed probe.
- One intermediate probe attempted coroutine-only waiting, which did not advance Compose's
  test clock to attach/update surfaces. It was stopped and retained as `probe-clock-failure.*`;
  its rows are invalid for codec comparison. The final probe uses Compose `waitUntil` and catches
  its specific timeout assertion, preserving failures without stalling surface composition.

Commands (run from the repository root):

```sh
./gradlew :app:testDebugUnitTest \
  --tests 'com.idealplayer.app.core.player.TrackDecoderSupportTest' \
  --tests 'com.idealplayer.app.core.player.PlayerManagerRaceTest' \
  --tests 'com.idealplayer.app.core.player.ExoReleaseBoundaryTest' \
  --tests 'com.idealplayer.app.core.player.VlcReleaseBoundaryTest' \
  :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=2 --no-parallel --console=plain
adb -s emulator-5580 shell am instrument -w -r \
  -e class com.idealplayer.app.core.player.NativeCodecCompatibilityTest \
  com.idealplayer.app.debug.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5580 shell am instrument -w -r \
  -e class com.idealplayer.app.core.player.NativeCaptionPreferencesTest,com.idealplayer.app.core.player.NativeResumePlaybackTest,com.idealplayer.app.core.player.NativeFallbackPlaybackTest \
  com.idealplayer.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## Earlier replacement proposal — not selected

The earlier proposal, superseded by the owner's decision to retain Jellyfin: build a pinned upstream AndroidX Media3 FFmpeg **audio** extension
against an independently audited LGPL-only FFmpeg configuration. Restore the original audio
codec coverage within Media3; do not use a GPL-declared Jellyfin AAR and change its label.
Exclude GPL/nonfree components and use only the required decoders. FFmpeg's own guidance recommends
dynamic linking and corresponding-source/build/notice delivery. The upstream extension build
uses static FFmpeg archives by default: adopting it unchanged is **not** a completed LGPL
distribution design. Provide the appropriate relinking/replacement materials and review the
actual linkage, including the JNI wrapper, before claiming suitability for closed application code.

Keep exact source versions, patches, build configuration, notices and binary hashes; verify four
ABIs, 16 KB pages and native security findings, then rerun this codec matrix and physical-device
audio routing tests. LGPL component obligations remain even when the application's own code is
closed. Codec patent rights are a separate question. FFmpeg itself is not offered under a
proprietary alternative license, so “buy a commercial FFmpeg license” is not a valid shortcut.

An independently licensed commercial decoder SDK is another option only if its written terms
cover the exact codecs, Android distribution and proprietary integration; no vendor is approved
or purchased by this review. Media3/VLC-only playback is not accepted as feature parity. Keeping
the project open is also an owner-allowed option, but does not by itself finish dependency
notices, corresponding-source or security obligations. No license switch or publication occurs here.

Primary references:

- [AndroidX supported formats](https://developer.android.com/media/media3/exoplayer/supported-formats)
- [Upstream Media3 FFmpeg audio module](https://github.com/androidx/media/blob/release/libraries/decoder_ffmpeg/README.md)
- [Exact prior audio build script](https://github.com/androidx/media/blob/7cc1056f840ce226598d3b990d4a6f7cd17e2831/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh)
- [FFmpeg licensing and compliance guidance](https://ffmpeg.org/legal.html)

The remaining native security/license and physical release gates in `NATIVE_DEPENDENCY_REVIEW.md`
and `PHASE_G_RUNTIME_MATRIX.md` remain open. No functionality is declared removed from the product
requirements; verify the restored decoder coverage and finish the remaining release gates.
