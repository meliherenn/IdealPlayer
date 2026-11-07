# IdealPlayer quality ledger

This is the release-facing source of truth for quality work, updated 2026-10-03. Phase F is
**PASS for emulator/local scope**, after the September 15 rejection and the recorded corrections.
G is in progress: the September 28 corrected AAB passes static checks and representative exact-artifact
runtime on a 16 KB phone emulator; native security review, remaining matrix, clean CI, physical and
frozen-upload gates remain open. H closes with external continuation publishing disabled;
I's handoff is prepared, acceptance open. Earlier A–E measurements are dated separately.
Detailed manual scenarios are in `MANUAL_QA.md`; player keys/focus are in `TV_REMOTE_CONTRACT.md`.

October 3 finalization adds 57 passing focused phone/TV/tablet cases after correcting the TV
emulator Home setup flag, plus 69 passing tooling tests and automatic successful-lab disk cleanup.
The clean Java 17 source-copy build passed after awaiting asynchronous test teardown; its 470-case
XML results were inspected before a host restart removed the temporary raw reports. This is not
reviewed-commit/remote CI acceptance. Detailed evidence and limits are in `PHASE_G_RUNTIME_MATRIX.md`.

October 3 verification supersedes the earlier deferred batch at the measured scope. All 470
JVM tests and 66 Python tooling tests pass. Debug/release lint reports zero errors and 117 warnings
per variant within the unchanged budget. Debug/test/release/benchmark builds, release SBOM, exact
APK/AAB contracts and all 18 native-library alignment/origin checks pass. Nine native/PIN and six
minified mobile fixture/playback cases pass on API 26, without skips or source drift. Fresh codec
JSON and PIN screenshots are verified in per-stage AGP retention. The 215-coordinate Maven OSV
scan has no known matches; the independent four-owner native security/license gate correctly
remains REVIEW_REQUIRED. See `PHASE_G_RUNTIME_MATRIX.md` for exact scopes and remaining cells.

VLC M4A time/progress/seek now works through its bundled avformat demuxer, retaining default
module discovery as fallback. Late native events respect pause; FFmpeg initialization logs only
error type. Native codec coverage is 14 fixtures / 42 probes: Media3 11/14, VLC 14/14, automatic
14/14; both M4A controls also exercise pause/resume/seek. The previous failing caption run and
initial JNI-mock harness failure are retained with their corrected runs.

The October 1 isolated ten-cycle samples pass unchanged thresholds for both engines, including
Media3's +8-thread limit. This single passing repeat does not establish a root-cause fix for earlier
API 26 Binder-pool growth; tablet mixed-process peak remains failed. Those measurements bind a
pre-pause-fix candidate separately from the final functional APK. Physical/remote CI and current
exact-AAB runtime acceptance are not inferred from successful debug/benchmark tests.

The owner chose to retain the GPLv3-declared Jellyfin audio extension after its removal reduced
codec support. The dependency and renderer are restored; `FFMPEG_REMOVAL_REVIEW.md` records the
experiment and restoration tests. Final release native/source compliance evidence remains open.
The retained LibVLC advisory and linked-license review remains open. No publication occurred.
Packaging now preserves/bundles common GPL/LGPL/Apache license texts,
without claiming complete dependency license clearance.

Status values: `PASS`, `FAIL` (observed defect or unsupported acceptance claim), `PENDING`,
`BLOCKED` (requires unavailable external state), `N/A`.

| Priority | Area | Automated | Emulator | Physical TV/device | Release condition |
|---|---|---:|---:|---:|---|
| P0 | Unit tests, lint, debug APK | PASS (470-case final run; no failures/skips) | N/A | N/A | Must remain green on every change |
| P0 | Release AAB, R8 and Play manifest | PASS (October 3 exact R8 APK/AAB static checks) | PASS (exact AAB-derived minified package, representative API 37 phone smoke) | N/A | Build and inspect the current upload AAB before release |
| P0 | Media3/VLC lifecycle | PASS (request/owner/surface/checkpoint tests) | PASS (C lifecycle; F: 10 confirmed cycles per engine, zero exit surfaces) | BLOCKED | Playback confirmation, Home/return and teardown pass |
| P0 | Engine fallback and VOD retry | PASS (fake-engine release order and preserved position) | PASS (focused phone/TV API 26/31/36 live/VOD/disabled fallback) | BLOCKED | Recovery retains VOD position with one active audio path |
| P0 | Rapid live-channel switching | PASS (50 queued requests, stale callback guards) | PASS (C: three per engine; F: 40 explicit application zaps) | BLOCKED | Native 50-switch/audio-path acceptance remains device work |
| P0 | TV D-pad and focus recovery | PASS (focused tests) | PENDING (API 26/31/36 smoke 7/7) | BLOCKED | No unreachable action, focus trap or lost focus |
| P0 | Credential and URL privacy | PASS (AES-GCM, artwork metadata/migration, privacy checks) | PASS (targeted HTTP error/replay logs: API 36.1 phone, API 26 TV) | N/A | No secret in logs, routes, saved state or worker input |
| P1 | Release dependency advisories | PENDING (215 Maven packages: no known OSV matches Sep 28; ten native review items open; candidate 3.7.6 rejected) | N/A | N/A | Native build/codec/backport applicability must be reviewed separately |
| P0 | Room migrations and data retention | PASS (JVM + exported v6/v7→v8) | PASS (D: 2/2, API 36 phone) | BLOCKED | Upgrade preserves all user columns; only ownerless EPG cache is discarded |
| P1 | 720p/1080p/4K layout and overscan | PASS (layout helpers) | PENDING (API 36 smoke 7/7 at each size) | BLOCKED | No clipped action or off-screen focus |
| P1 | TalkBack and system captions | PASS (resource/caption-observer/selection/layout tests) | PASS (API 36 phone/TV representative TalkBack and Media3/VLC native-caption journeys) | BLOCKED | Physical speech/display and wider control coverage remain |
| P1 | Cold start, guide scroll and memory | PASS (F local budgets) | PASS (1 GiB populated journey; frames measured but non-gating) | BLOCKED | Physical startup/frame/profile and sustained memory acceptance remain |
| P1 | Baseline Profile in Play AAB | PASS (September 28 current AAB profile) | PASS (API 36 generation) | BLOCKED | Current upload AAB embeds profile; physical profiled/unprofiled comparison remains a release gate |
| P1 | 64-bit and 16 KB native compatibility | PASS (September 28 corrected static check) | PASS (API 37 x86_64 16384-byte pages, both engines; physical arm64 pending) | BLOCKED | Exact current upload AAB and arm64 libraries pass checks |
| P1 | 20K catalog / 100K EPG stress parsing | PASS (production import/refresh, unique EPG persistence, bounded records/batches) | PENDING (20k-import device PSS is unmeasured) | BLOCKED | Host import timing is not device PSS; validate representative provider sizes on hardware |
| P1 | Catalog and Guide paging | PASS (SQL permissions/count/pages, all-page traversal, cancellation/retry) | PASS (representative populated Home/Guide navigation) | BLOCKED | Wider per-screen D-pad and provider-catalog acceptance remain |
| P1 | API 26/31/36 regression matrix | PASS (JVM) | PASS focused native set on current API 26 TV, API 31 TV and API 36.1 phone (4/4 each); broader navigation/codec cells remain | BLOCKED | Startup, navigation and playback smoke tests pass |
| P1 | Mobile/tablet rotation, PiP and adaptive layout | PASS (window/gesture/layout/playback tests) | PASS (C: API 36 phone/tablet 4/4, both engines) | BLOCKED | API 26/31 phone jobs and physical PiP/gesture checks pass |
| P2 | Google TV Continue Watching/Engage | N/A (H closed with explicit disabled decision) | N/A (publishing absent) | N/A for this release | Reopen H before any external continuation publishing; app-local resume remains available |
| P2 | Voice search and assistant commands | PASS (intent/manifest/session contract) | PENDING | BLOCKED | No microphone permission; cancel/error paths recover focus |

## Status update rule

- Automated status changes only with a reproducible Gradle or verification command.
- Emulator status records image API level, resolution and command or test class.
- Physical-TV status records device family, Android TV version and tested remote type; never record
  playlist credentials or real provider URLs.
- A P0 row cannot be waived for production. A P1 waiver requires a written risk note. P2 work may
  be deferred without blocking the core player release.

## Current reproducible evidence

**G remains IN PROGRESS.** `PHASE_G_RELEASE.md` records the first local tranche and remaining
work. `build/phase-g-2026-09-23/final-status.json` links corrected 441-case JVM coverage,
22 Python checks, lint (116/117 warnings), current APK/AAB static checks and the 215-component
release SBOM. The three timing-sensitive stress cases are outside coverage mode. The first
coverage measurement was incomplete; the corrected run includes Robolectric sandbox execution.
JVM line/branch coverage is 28.61%/11.49%, not an application-completion percentage.
The September 24 continuation (`build/phase-g-security-2026-09-24/final-status.json`) passes
33 Python, four web and one Edge tests; OSV returns no known match for all 215 Maven packages.
Unexpected skips now fail; only exact, reasoned device-specific allowances are accepted.
Native advisory/native-log/artwork-cache review, remaining tablet/navigation/codec runtime cells and
clean JDK 17 CI remain open.


**F independent review: PASS — emulator/local scope.** `PHASE_F_PERFORMANCE.md` and
`build/phase-f-completion-2026-09-23/final-status.json` define the exact scope. The September 15
audit rejection and its original files remain archived; the earlier unsupported PASS was not reused.

- `final-gates-001`: full suite, 444 cases / 88 suites, two failures, zero skips.
- `focused-and-builds-002`: eight affected tests pass after the query/fixture fixes; lint and all
  requested APK variants build. `unit-resolution.json` records 444 resolved cases with no remaining
  failure/skip, explicitly using focused corrections rather than a second full run.
- `native-002`: Media3/VLC component methods pass 10 cycles each. Maximum sampled active PSS:
  237.83/268.79 MiB; settled deltas +8.29/−24.66 MiB; thread deltas +2/+2; FD deltas +4/+9.
  Valid attached surfaces and engine-owned references are released. Native heap reachability
  and universal leak absence are not claimed. The enclosing run failed its separate Guide journey.
- `journey-007`: full populated 1 GiB API 36 TV journey passes, with 40 explicit zaps and three
  measured settled PSS values of 88,847 / 75,326 / 86,208 KiB. Raw/JSON sample equality is verified.
  Earlier harness errors and the `journey-006` monotonic-PSS failure remain archived.
- Startup cold/warm medians: 4,237/208 ms. Frames: 2,729 total, 771 janky (28.25%), p95 89 ms,
  **MEASURED_NON_GATING_EMULATOR_RESULT**. Physical comparisons remain open.
- Lint: zero errors, 115 warnings ≤129. Privacy checks and 16 Python checks pass. Current release
  APK SHA-256: `400c86d0b81aafcfee1fe62e68f3bdc73711a9a41102bc980f51fe197b3458b9`;
  compiled Baseline Profile is embedded. The current upload AAB is not recertified here.

Source snapshots and APK hashes bind the results to the working tree. Later device-harness changes
leave production app source/APKs unchanged. Thresholds were not relaxed. Device import PSS and
worst-case real-media/provider memory are outside the synthetic measurements, and the 112.720 s
host refresh plus 98 ms Guide query remain documented observations requiring hardware follow-up.

## Historical E and earlier evidence

E is complete at source/emulator scope. Its current build gate (`build/phase-e-2026-09-15/final-build-002/result.json`)
passes lint, debug APK, R8 release APK and androidTest APK; lint is 0 errors, 107 warnings and
1 hint, within the 129-warning budget. `final-tests-001/result.json` passes 20 focused tests in
four suites. API 36 phone and TV runs cover populated TR/EN/font-scale layouts, Guide/dialog/PIN/
process restoration, Search in TR/EN/RTL, TV TalkBack focus restoration and native caption language,
enable/disable, scale/style and audio-description behavior for both Media3 and the shipped LibVLC.
The historical full E run passed 414 tests/82 suites before the caption-listener change; the later
20-test suite is the affected-area verification. See `PHASE_E_ACCESSIBILITY.md` for exact per-run
counts and limitations. Physical speech/display/remote/OEM/overscan/audio checks and API 26/31
runtime evidence remain release work.

D passes 409 unique JVM tests in 80 suites with no skips; the full run passed 408 and its only
failed test passed a targeted retry after fixing virtual-time/real-IO coordination. See
`build/phase-d-2026-09-10/unit-results.json` for per-test evidence. Final debug lint has 0 errors,
114 warnings and 1 hint. The debug and R8 release APKs pass `ui-build-005/result.json`; D
artifact hashes are in `artifacts.json`. Privacy boundaries and the lint warning budget pass.

D's exported-schema migrations pass 2/2 on API 36.1 phone image/SDK 36, x86_64, 1080×2400/420 dpi.
`phone-migration-001/verification/result.json` records schema validation, every old user-data column,
EPG cache reset and owner deletion. There were no source edits during that run. Subsequent source
changes only expose the tested episode force-refresh action in Detail and add its TR/EN strings;
lint and both APK builds passed afterward. Data/player tests were not repeated for this UI wiring.
`PHASE_D_DATA.md` and `final-status.json` describe D's scope; post-E device and release checks are
tracked above.


The final C gate passes 389 JVM tests across 73 suites with no failures or skips. Debug/release
lint each has 114 warnings, one hint and no errors (`114 <= 129`). Debug APK, minified/R8 release
APK, release AAB, benchmark target APK and benchmark test APK assemble. Exact commands, source
hash, JUnit results, artifact SHA-256 and byte sizes are in
`build/phase-c-2026-09-10/final-gates/result.json`; check outputs and the combined summary are in
`artifact-checks/results.json` and `final-status.json` under the same date directory.

C's final native runs use the same recorded source hash as that gate, with no source changes
during the runs. `tv-lifecycle-001/verification/result.json` passes 2/2 on API 36 TV x86 at
1920×1080/320 dpi; `phone-playback-003/verification/result.json` passes 4/4 on the API 36.1 phone
image (SDK 36, x86_64) at 1080×2400/420 dpi. Both engines are selected explicitly with automatic
fallback disabled. TV tests cover progress/surface attachment stability, three zaps per engine,
Home/return and Back release. Phone tests cover rotation, locked/unlocked seek, PiP/full-screen
return and Back release. Tablet tests resize the same AVD across the inline-layout threshold,
verify engine release with a retained nav entry, and confirm clean reselection. No test skips.
Fixtures are silent synthetic video served only on localhost. These results do not certify audio
output, forced native fallback or physical decoder behavior. Both AVDs use 4 KB runtime pages;
the separate 16 KB result below is an artifact inspection.

Earlier A evidence records seven connected smoke tests on API 26 and API 31 at 1080p, plus API 36
at 720p, 1080p, and a 3840×2160 emulated panel (1920×1080 logical app surface). The earlier
connected benchmark records a 359.1 ms profiled median cold start versus 381.8 ms unprofiled.
Guide, player-open, zap and focus frame CPU p95 values are 139.9, 314.0, 130.9 and 100.7 ms across
five populated iterations. All 40 measured zap requests reached a newer confirmed playback state.
Release Baseline/startup profiles were generated on the API 36 AVD and kept separately.

The earlier expanded API 36 suite also passes on both device families: the clean phone AVD ran eight
applicable tests with three TV-only skips, while the TV AVD ran ten tests with the phone rotation
test skipped. The phone run covers an actual portrait/landscape activity transition, a 200% font
scale navigation layout, and selected-item recovery in a 420 dp compact tablet rail. Its separate
benchmark-release journey also confirms localhost-only synthetic playback survives landscape
surface recreation and PiP without replacing the request. It also checks compact landscape control
reachability, screen lock, blocked gestures while locked, restored double-tap seek after unlock,
and playback release on exit. API 26 and 31 phone jobs are defined in CI but are not yet claimed as
executed evidence.

Room versions 6 and 7 are packaged as instrumentation-test assets. A device-side
`MigrationTestHelper` case constructs the exported v6 database, migrates it to v7, validates the
complete generated schema, checks playlist/channel/favorite/history retention, collapses duplicate
EPG slots, and verifies the v7 replacement constraint. This case passed in both
`build/phase-a-2026-09-07/tv-debug/result.json` and
`build/phase-a-2026-09-07/phone-lab-004/phone-debug/result.json`. The enclosing 12-case suites are
`PASS_WITH_SKIPS` for form-factor-specific cases; `migration_6_7_validates_schema_and_retains_user_data`
has no failure or skip in either archived JUnit report. D separately validates both v6→v8 and v7→v8 against the exported v8 schema, as recorded above.

The C release AAB contains 18 native libraries; its 64-bit arm64/x86_64 ELF segments and bundle
page alignment pass the 16 KB checker. The historical A full 1 GB API 36 low-RAM journey measured 62,664,
64,901 and 66,368 KB total PSS after one warm-up and three stabilized loops, passing the 280 MB
limit without material monotonic growth in the earlier A run. This does not certify current F;
its simpler launch/Home-only sample is an incomplete journey. Accessibility review, native
50-switch/audio-path acceptance, forced fallback on device, API 26/31 phone execution, and physical
rows remain open. The 50 queued-request contract is covered by C's JVM tests; it is not a native
50-switch measurement. See `PERFORMANCE.md` for exact emulator caveats.

## September 25 privacy and compatibility correction

See `PHASE_G_RELEASE.md` and `build/phase-g-privacy-2026-09-25/final-status.json`. Closed observed
issues: Coil response-header persistence, native VLC full-MRL logging, native error state overwrite,
and API 26 audio-description-listener class resolution crash. The final old-API fix passes API
26/31/33 observer lifecycle tests and both real native engines on API 26 TV. The API 36.1 phone
privacy run passed before that final isolation change. Lint: 0 errors, 117 warnings <=129.
38 Python checks cover the evidence runner, including measured old-Android page size and TV identity.

G remains open for exact native advisory mapping, the rest of the current device matrix, rebuilt
release artifacts/runtime and clean JDK 17 CI. Old release evidence must not certify the new source.


## September 28 native and release evidence

`build/phase-g-native-2026-09-28/final-status.json` binds the accepted 3.7.2 artifacts and the
same-source phone/TV/release checks. Phone API 36.1 passes 4/4 privacy/replay/native-caption cases;
API 26 TV passes 2/2 privacy/replay cases. The observed native release race is fixed by detaching
main-thread state before IO destruction. A new JVM interleaving test passes; 95 existing player
cases and that corrected new case reconcile to 96. The earlier full 447-case run is historical.
Current R8 APK/AAB, both lint reports (0 errors, 117 warnings), manifest/profile/privacy and static
18-library alignment checks pass. These are debug component journeys plus static release checks,
not minified runtime or full device-matrix acceptance.

`NATIVE_DEPENDENCY_REVIEW.md` records exact source/configuration/advisory mapping. 3.7.6 is rejected
because replay after a synthetic HTTP error failed repeatedly; 3.7.2 passes the same assertions.
The current 215-Maven-package scan has no known match, but ten embedded-native review items and
linked-library license work remain. **G2 and the overall G release gate are still open.**


## September 28 — exact release resume correction

`build/phase-g-runtime-2026-09-28/final-status.json` records **448/448 JVM tests**, debug and
release builds, lint **0 errors / 117 warnings** per variant, **2/2 native delayed-input tests**,
and corrected minified release playback on measured 16 KB pages (API 37 x86_64 phone).
The first release journey exposed VLC dropping the initial VOD seek when preparation exceeded
500 ms. The fix waits for a seekable input; tests also cover later user seeking and a new request.
The corrected AAB-derived package renders with both engines, preserves catalog/history across
restart, and resumes VLC at the saved checkpoint through the ordinary production UI.
Zero target ANRs/crashes were observed; four unrelated device events are retained separately.

G5's representative local smoke passes. This does not close G2 native advisory/license review,
G4's wider current matrix, G6 clean JDK 17 CI, or physical/upload/Play acceptance. Earlier native
HTTP/privacy/caption results predate the resume-only correction and are not relabeled as reruns.
All 18 native-library bytes are unchanged from the reviewed retained LibVLC 3.7.2 package.
See `PHASE_G_RELEASE.md` for current hashes, source identity, scope and failed-run evidence.

The focused G4 continuation also passes on fresh API 26 TV, API 31 TV and API 36.1 phone AVDs
(4/4 each, zero skips/failures) under the same source snapshot. These runs close the current
native phone/TV cell; tablet, navigation, codec, physical and clean-JDK-17 gates remain separate.
The same tree's JVM suite also passes 448/448 under Temurin JDK 17.0.20.1; clean-checkout CI
acceptance is still required for G6.

## Latest mobile and handoff update

The final API 36.1 phone run at
`build/phase-g-runtime-2026-09-28/mobile36-current2/verification/result.json` passes all 30
executed cases out of 35, with five expected device/setup skips and zero failures. The source
hash is `3f1c16061e3b871c1d0d4b0e1566de6097f28e4cf81fb32e952534c00e1c1030`.
Guide semantic targets were restored after two initial test failures; all eight focused
accessibility cases also pass. This adds phone navigation/rotation, composed tablet-rail layout,
Guide actions and native regression evidence, not physical/tablet-device or dedicated reader acceptance.
Post-correction debug lint passes with 0 errors / 117 warnings / 1 hint, within the existing budget.

H's explicit disabled decision is in `PHASE_H_GOOGLE_TV.md`; I's physical and Console checklist
is in `PHASE_I_RELEASE_HANDOFF.md`. G2, the remaining G4 cells, G6 and I acceptance remain open.
The previously smoked AAB predates the Guide semantic-tag edit and is not a frozen current upload.


## September 29–30 — runtime corrections; final checks deferred

See `PHASE_G_RUNTIME_MATRIX.md`. The mobile split-view measurement fix passes both inline
engine cases on API 31; corrected fullscreen tests pass both engines through lock/seek/rotation/
PiP/Back. The x86 benchmark ABI correction permits API 26 startup (five launch/rotation loops).
API 26 regular debug has 27 passes, five expected skips and one PIN-observation failure; its
last keyboard-window correction is not yet compiled/tested. Media3 process-thread growth still
fails the unchanged budget (Binder-named growth dominates the retained diagnostic snapshots).
Tablet mixed-process VLC peak PSS also remains failed despite separate isolated component passes.

The exact retained AAB's 18 native libraries map to four SBOM coordinates. Python tooling has
46 passing cases, including eight new native-inventory cases. This does not clear security or
license obligations. The independent tablet CI cell and fresh-process memory stages are wired;
remote CI acceptance is still pending.

At the user's September 30 request, further builds/tests/lint are deferred to one final batch.
No test runner/emulator was active when handled. Do not present the deferred batch, interrupted
API 26 playback stage, or final PIN edit as verified. G2, remaining G4, G6 and I remain open.


September 30 G3 implementation adds full-run TV/mobile event collection with failure-code
preservation, process-field event attribution, and CI release APK/AAB/mapping/SBOM retention.
Eight new tooling regression cases are prepared. All execution and validation are deferred
by explicit user request; no new PASS or phase closure is claimed. See `PHASE_G_RELEASE.md`.
