# IdealPlayer — current master-plan status

**October 27 continuation:** LibVLC is now checksum-pinned to `3.7.2-idealplayer-remediation.5`. T8211 is backported for four ABIs; 14 audio/stream cases, four video cases, captions, VOD resume and live/VOD fallback pass on the physical TV. The new signed version 43 package is prepared, but broad native/security/distribution and reviewed revision/CI/Play gates remain open. See [current handoff](VLC_T8211_RELEASE_2026-10-27.md). No old JVM/menu/soak suite was repeated.

Updated: 2026-10-21. Existing uncommitted work is intentional.

October 21 continuation: the final candidate builds successfully, passes all 482 unit
cases, lint and artifact/native/privacy checks. The physical TV's three final form
regressions, actual edit/test/save journey and owned live playback pass. The fresh phone
VLC soak **PASSES after 3614.63 seconds** at **249.55 MiB peak**, **-22,454 KiB drift**.
Its 61 confirmed playback checks, three zaps and four background/return cycles pass.
This closes the measured production VLC memory regression on this phone. The older
Media3 soak, codec tests and earlier panel tests retain their original artifact scopes.
Current evidence: `build/device-continuation-2026-10-21/` and the physical-device reports.
The existing TV version 42 account is preserved; TV testing uses a separate debug app.
No Play upload, source publication or remote CI claim is made.

Physical phone testing exposed a Qualcomm ALAC crash (fixed and retested),
an actual-account catalog timeout (fixed and verified), and two debug instrumentation
peak-memory failures that remain open. The earlier VLC production soak failed its peak budget; the October 21 corrected candidate passes the same full-length budget on this phone. See physical phone evidence (`docs/archive/PHYSICAL_PHONE_VERIFICATION.md`, not in git).
Earlier emulator passes below do not clear these physical acceptance gates.

Latest performance work is verified on the phone: 16,007 actual-account catalog items imported
in approximately 12 seconds in the minified local release. Bounded Home queries, compiled
title patterns, encrypted batch publication and a 15-minute foreground freshness window reduce
repeated work. The current 482 JVM tests and debug/release lint/build checks pass. This closes the measured
import regression; it does not close the remaining release, physical memory or TV gates.

The implementation and local verification below are complete at their stated scope. **The whole
A–I release plan is not complete:** G and I still contain the explicit gates listed below. No source
publication, Play upload or rollout has occurred. Jellyfin FFmpeg remains enabled, as requested;
codec support has not been removed to bypass security or distribution work.

## Phase status

| Phase | Current scope | Detail |
|---|---|---|
| A | Complete locally: verification infrastructure, navigation and baseline checks | A verification (`docs/archive/PHASE_A_VERIFICATION.md`, not in git) |
| B | Complete at source/test scope: credentials, parental access, atomic imports and migration | B security (`docs/archive/PHASE_B_SECURITY.md`, not in git) |
| C | Complete at documented emulator scope: playback ownership, fallback, lifecycle and resume | C playback (`docs/archive/PHASE_C_PLAYBACK.md`, not in git) |
| D | Complete locally: catalog/EPG ownership, Room v8, routing and refresh | D data (`docs/archive/PHASE_D_DATA.md`, not in git) |
| E | Complete at documented scope: layout, localization, focus, large fonts and captions | E accessibility (`docs/archive/PHASE_E_ACCESSIBILITY.md`, not in git) |
| F | Production VLC phone soak passes; debug/software and broader hardware budgets remain open | F performance (`docs/archive/PHASE_F_PERFORMANCE.md`, not in git) |
| G | Open: native security/source delivery, current exact-AAB acceptance and reviewed-revision CI | G release (`docs/archive/PHASE_G_RELEASE.md`, not in git) |
| H | Closed with external Google TV continuation publishing disabled; local Continue Watching remains | H decision (`docs/archive/PHASE_H_GOOGLE_TV.md`, not in git) |
| I | Corrected production VLC phone soak passes; broader hardware/Play acceptance remains open | I handoff (`docs/archive/PHASE_I_RELEASE_HANDOFF.md`, not in git) |

These are seven scoped closures, not a weighted completion percentage or release approval.

## Latest completed work

- The main repository now resolves the locally rebuilt and checksum-pinned
  `org.videolan.android:libvlc-all:3.7.2-idealplayer-remediation.4` AAR. It retains LibVLC,
  Jellyfin FFmpeg and all configured playback paths; the exact AAR/POM are vendored under
  `third_party/maven/`.
- The October 5–6 final local verification passed 470 JVM tests, debug/release lint (0 errors,
  117 warnings), debug/test/release/bundle builds, SBOM, native inventory and 16 KB alignment.
  The exact `.2` package passes the native phone matrix and the retained tablet/API-26 resource
  journeys. No target ANR or crash was recorded.
- The mixed tablet process now stays within the unchanged 280 MiB peak budget after the caption
  diagnostic allocation fix: LibVLC peak 280,794 KiB (274.21 MiB), settled change -2,031 KiB,
  thread change -3 and FD change +9 over ten cycles. The API-26 Media3 rerun peaks at 78,678 KiB,
  settled change +2,985 KiB and thread change +2. These are scoped emulator results, not physical
  device certification.
- A local source-delivery staging manifest binds 303 source, patch, notice and build-input files
  (about 864 MB) to hashes. AndroidX `graphics-path` 1.0.1 and DataStore 1.2.1 native source
  archives were inspected from official release commits; this is preparation for review, not a
  published source offer.

- Native remediation now has hash-pinned source preparation: exact Jellyfin/Media3/FFmpeg trees
  with notices, plus retained VLC core/Android patches and a candidate FFmpeg 8.1.2 recipe with
  eleven upstream security patches. Independent preparation reproduced the recipe/patch hashes;
  11 source-tool safety/integration tests pass. ARM64, ARMv7, x86_64 and x86 native libraries
  and the combined candidate AAR build successfully. All 12 packaged native entries match their
  harvested build outputs; both 64-bit ABIs pass 16 KB ELF LOAD alignment. Candidate runtime
  acceptance passes on the API 36.1 phone after correcting an early audio-counter observation
  in the codec test; VLC/auto each decode 14/14 fixtures, and nine native behavior cases pass.
  The API 26 x86 TV also passes all 10 cases, including the full 42-probe codec matrix.
  ARM device and release acceptance remain open.
  JDK 17 produces all 140 Java classes byte-identically to the current published AAR.
  G2 findings and all production dependency versions remain unchanged.
- Debug/release assets now copy only `third_party/licenses`; native preparation scripts/patches
  stay out of the APK. Both asset merges pass, preserving all license-file bytes and paths.
  The October 4 main JDK 17 debug build and lint pass (0 errors, 117 warnings, unchanged budget);
  all four license assets match their source bytes in the APK. This refreshed APK and lint
  reports are retained under `build/native-remediation-2026-10-03/main-final-artifacts/`.

- VLC uses its bundled avformat demuxer for M4A with normal discovery as fallback. ALAC/AAC time,
  pause/resume and forward/backward seek pass. Late native events cannot undo pause. FFmpeg
  initialization logs only the exception type.
- The main build passes 470 JVM tests, debug/release lint (0 errors, 117 warnings each), debug/test/
  release/benchmark builds, SBOM, artifact contracts and 18-library native alignment/origin checks.
- A separate source snapshot built with checksum-verified Temurin 17.0.20.1. Its test cleanup race
  was corrected by awaiting VLC's IO release before resetting Main. The corrected build passed;
  94 XML suites / 470 passing cases were inspected. The host subsequently restarted and removed
  the temporary checkout, so its raw reports/artifacts were not retained. Its log and source/JDK
  manifests remain; this is not a clean reviewed Git revision or remote CI acceptance.
- The latest additional device batch passes **57 tests, no failures/skips** after the recorded TV
  setup correction: independent tablet 8; API 31/36.1 phones 11 each; API 26/31/36 TVs 9 each.
  Native fallback/caption/resume and minified playback/lifecycle cases are scoped separately.
  API 26 phone's earlier final 9 native/PIN and 6 mobile cases also pass. See the runtime matrix
  for exact evidence and the failed/interrupted attempts, which remain retained.
- API 26 TV's Home failure was a lab setup defect: `tv_user_setup_complete` was missing and the
  app stayed resumed. Provisioning that flag makes both unchanged engines pass Home/return/Back.
  The test now verifies the launcher actually opened and records failure state/screenshots.
  CI provisions this flag and runs TV lifecycle tests on API 26/31 as well as API 36.
- All **80 Python verification-tool cases** pass, including 11 native-source checks. The cleanup tests protect retained diagnostics,
  symlink boundaries and repeat execution; workflow YAML and shell syntax also pass.
- Successful isolated emulator labs automatically discard their mutable disks; `--keep-disks`
  opts into retention. Failed labs remain available for diagnosis.

The strict native codec report covers 14 synthetic fixtures / 42 probes: Media3 11/14,
forced VLC 14/14, automatic selection 14/14. This is not hardware codec/HDMI/HDR certification.

## Artifacts and cleanup

The following October 3 archive is historical; the current candidate and current source changes
are recorded at the top of this document.

The retained application packages and their hashes are in
`build/phase-g-continuation-2026-10-03/artifact-manifest.json`. The debug APK is
`build/phase-g-continuation-2026-10-03/artifacts/app-debug.apk` (SHA-256
`6c8f10290f9d236c53efe2d5c8d3ec0c2301fae89de95979ea385b0863236220`). The newer edits affect
tests, tooling, documentation and license-asset packaging; production playback code and dependency
versions remain unchanged.

Finalization evidence and cleanup manifests are under `build/finalization-2026-10-03/`.
Retired lab disks, obsolete downloaded candidates and regenerable intermediates were removed;
configuration, historical failures, native research and the verified application packages remain.
The previous 495-line continuation history is retained there as
`implementation-progress-before-consolidation.md`; phase-specific documents retain the detail.

## Remaining work, in order

1. **G2:** complete the four-owner linked-license/source review and disposition the native advisory
   ledger. The `.4` LibVLC candidate retains the recorded FFmpeg fixes with byte-bound evidence,
   but the overall embedded-component security/license review remains `REVIEW_REQUIRED` until the
   exact final artifact and corresponding-source/relinking package are reviewed. See [native review](NATIVE_DEPENDENCY_REVIEW.md) and [source distribution](SOURCE_DISTRIBUTION.md).
2. **G4:** the previously failing tablet and API-26 resource cells now pass unchanged budgets in
   fresh emulator processes. Remaining ARM/low-memory coverage, HDMI/HDR, remote, VLC peak remediation and broad hardware
   acceptance remain separate. See runtime matrix (`docs/archive/PHASE_G_RUNTIME_MATRIX.md`, not in git).
3. **G5/G6:** freeze the reviewed source/upload identity, verify runtime from the exact final AAB,
   and pass all required clean JDK 17 CI jobs for that same revision. The latest observed remote
   workflow runs are July revisions and cannot certify this uncommitted work.
4. **I:** resolve and retest the VLC production peak-memory failure; complete the remaining
   low-memory phone/TV, remote, Bluetooth/HDMI/HDR and arm64/16 KB checklist. Both current-phone
   60-minute sessions are executed. Then perform explicitly authorized Play internal testing
   and release steps.

Do not repeat completed suites simply because the conversation resumes. Test changed areas and
unresolved failures, preserve artifact identity, and keep physical/remote/native-review gates honest.
