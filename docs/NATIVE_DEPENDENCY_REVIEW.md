# Embedded native dependency review — 2026-09-28

**October 27 current candidate:** `.5` adds the verified T8211 backport and passes the targeted physical-TV matrix. The four native-owner security/license decisions remain open; previous bounded fixes are preserved. See [exact build/runtime evidence](VLC_T8211_RELEASE_2026-10-27.md). Older candidate sections below are historical.

**Java metadata correction — October 12, 2026:** the selected package is now
`3.7.2-idealplayer-remediation.4`, AAR SHA-256
`e94e2fc02d754012d3e3c3f0e5d7aec29a3ee39560baf23002763547d6355334`.
It refreshes Media's track snapshot when an enumeration starts, addressing early empty
snapshots that otherwise hide late live-video dimensions. Only `Media.class` changes;
139 Java classes and all public signatures remain unchanged. All 12 native entries match
`.3` byte-for-byte, retaining its fourteen security patches and all configured features.
The new direct Java/JNI regression passes on the physical phone after deliberately querying
an empty track list before playback. Broader runtime and resource results are recorded in
`PHYSICAL_PHONE_VERIFICATION.md`. `remediation-4-build.json` links exact bytes to `.3` evidence;
four-owner security/license/source-delivery review remains open.

**Current package update — October 12, 2026:** the selected package is now
`3.7.2-idealplayer-remediation.3`, AAR SHA-256
`6c23a6bb5171d2d1768ee4a138997c73900cb36adfd36f5a92b466edbd33f32a`.
The fresh exact-commit OSV scan identified two additional HLS findings in enabled code:
CVE-2026-107695 (recursive child playlists) and CVE-2026-107697 (child protocol/extension
checks). Both upstream fixes are applied and compiled for all four ABIs. The new mbedTLS
finding CVE-2026-107660 is also patched, although that backend remains disabled.
Fourteen patch hashes and complete source commits are pinned in `sources.lock.json`.
All 140 Java classes and public JNI/LibVLC symbols remain unchanged; 64-bit alignment passes.
The ARM64 direct-FFmpeg regression passes three bounded, in-memory cases without network
or private file access. Whole-app `.3` runtime acceptance and linked-license/source review
remain separate gates. Earlier `.2` runtime evidence below is historical.

Primary fixes: [HLS recursion](https://github.com/FFmpeg/FFmpeg/commit/a4ddaba8bb7811b1a3afaad59fe6555e720d4754),
[child URL checks](https://github.com/FFmpeg/FFmpeg/commit/01044d04536eec6e2f5f48ef404cf45d15feb461),
[mbedTLS hostname check](https://github.com/FFmpeg/FFmpeg/commit/0cd2a70eacd510c2efed48b9fc177c7cb2bc549f).
Build evidence: `third_party/native/evidence/remediation-3-build.json`; local regression
and advisory responses: `build/native-remediation-2026-10-11/` and
`build/physical-phone-2026-10-07/native-advisory-refresh/`.

**Current package update — October 6, 2026:** the main Gradle graph now selects the locally
rebuilt `3.7.2-idealplayer-remediation.2` AAR, SHA-256
`6940e7cdf0c53a7c5875266a7dd5888e0e3374b10cf8da7496fbfdc50b208fba`, with its POM SHA-256
`23b02c9ecebaaf651d07a6a156ae1ec57aa5b3ff2dd14686f0a396a534776648`. The package contains
LibVLC 3.7.2/JNI with FFmpeg 8.1.2 and eleven hash-pinned upstream fixes, including the two
RSCC/TIFF fixes added on October 4. Four ABIs build successfully; all packaged entries match
their build outputs, both 64-bit ABIs pass 16 KB alignment, and the API 36.1 phone matrix passes
with the exact `.2` bytes. The release AAB inventory is complete, but the native review ledger
remains `REVIEW_REQUIRED`: a locally rebuilt binary and source staging package do not by themselves
constitute a legal/security opinion or a published corresponding-source/relinking offer.

AndroidX `graphics-path:1.0.1` and `datastore-core-android:1.2.1` official release-module source
archives were added to the local review evidence. Their native C++ sources and Apache headers were
inspected; the published AndroidX AAR/source build correspondence and all linked toolchain notices
still require owner review. Current evidence is under `build/native-remediation-2026-10-04/`.

**October 3 follow-up:** the final local AAB contains 18 matched native libraries owned by the
same four coordinates. The hash-bound native review gate has now run and returns REVIEW_REQUIRED;
all four owner reviews and the ten advisory items remain open. The 215-package Maven scan reports
no known OSV match, which does not clear embedded native code. Evidence is in
`build/phase-g-continuation-2026-10-03/` (inventory, review, SBOM and artifact manifest).

Publisher metadata now lists stable **3.7.7** as newer than rejected 3.7.6. It has **not been
adopted or runtime-tested**. Its Android build pins libvlcjni
`0b8dc65efb203c86a0476bc337ddd99ecf1c0ef6`, which pins VLC
`84177b2273abc5c4300234e6e18b55a4d2dd5a03` plus Android patches. The published FFmpeg recipe is
byte-identical to the inspected 3.7.6 recipe and still selects the 8.1.2 release tarball. The 160
VLC core commits between 3.7.6 and 3.7.7 are retained in two comparison pages; this is provenance
research, not a binary audit or applicability resolution. No existing finding is waived. The
September 30 “no newer stable” observation below is historical. Future candidate evaluation must
repeat error recovery/caption/codec journeys and inventory exact AAR bytes before replacing 3.7.2.
Primary sources: [3.7.7 Android build](https://code.videolan.org/videolan/vlc-android/-/blob/libvlc-3.7.7/buildsystem/compile.sh),
[pinned VLC recipe](https://github.com/videolan/vlc/blob/84177b2273abc5c4300234e6e18b55a4d2dd5a03/contrib/src/ffmpeg/rules.mak).

## Retained-core remediation candidate — October 3–4

The retained 3.7.2 JNI/core sources and their 20 Android patches are assembled with an FFmpeg
8.1.2 contrib recipe and nine hash-pinned upstream security patches. The nine patches apply
without fuzz to 8.1.2. A second preparation from locked archives reproduced the active build
recipe and every security patch byte-for-byte. The original feature/license selection remains
in place; this candidate is now selected by the main Gradle graph as the locally pinned `.2`
remediation package. The historical statement that production dependencies were unchanged applies
to the `.1` candidate snapshot below, not to the current October 6 working tree.

`third_party/native/sources.lock.json` records source and patch provenance; the accompanying
README documents preparation, exact Git identities and build prerequisites. Evidence is in
`build/native-remediation-2026-10-03/`. Source preparation and its safety tests passed. Native
compilation succeeds for ARM64, ARMv7, x86_64 and x86, including the combined JNI AAR.
All 12 packaged native entries match their harvested build outputs. Both 64-bit ABIs have
16 KB ELF LOAD alignment. JDK 17 reproduces all 140 published Java classes byte-for-byte.
The build also needed explicit pre-C23 language selection, missing gpg-error pkg-config
metadata and selection of the protobuf-lite runtime required by Chromecast. These build
fixes are documented and hash-pinned; no playback module was disabled to obtain a build.
ARMv7/x86_64 compilation resumed after the host restart and completed on October 4; the
additional x86 build also completed. The isolated candidate is
`org.videolan.android:libvlc-all:3.7.2-idealplayer-remediation.1`, AAR SHA-256
`21f0f8b7cdf745600847a9cfb403af72a9ed1e97dd981c0fb159ac757e440280`.
The compiled FFmpeg directories for all four ABIs report 8.1.2; dry-run reverse checks locate
all nine security patches without fuzz. Their generated component configurations agree:
512 decoders, 184 encoders, 358 demuxers, 182 muxers, 67 parsers, 28 protocols and 13 bitstream
filters. These are configuration counts, not a claim that every component was exercised.
`compiled-ffmpeg-evidence/` retains the checks, configuration and static-library hashes.

The isolated app snapshot uses a local Maven repository and a temporary verification commit;
this is neither the main repository revision nor G6 CI acceptance. Its first APK packaging
attempt failed before any device test, without an explanatory exception message. The unchanged
source built successfully on the separate stacktrace-enabled retry; both attempts are retained.
The candidate APK contains all 12 exact native AAR entries and excludes native build-source assets.
The API 36.1 x86_64 phone passes the nine fallback/resume/caption/log-privacy cases, including
actual playback recovery after HTTP failure. The first codec run sampled automatic TrueHD's
audio counter too early: the retained VOD position and video frame satisfied its wait while
the counter was still zero. Waiting for actual audio output within the same 20-second limit
passes the corrected full matrix: Media3 11/14, forced VLC 14/14 and auto 14/14. The APK is
unchanged between these attempts. Both the failed observation and corrected report are retained;
no codec assertion was removed. The API 26 x86 TV passes all 10 cases with no failures/skips,
including VLC 14/14 and auto 14/14 across the same 42-probe matrix. Neither device records a
target ANR/crash. `candidate-runtime-acceptance.json` binds these results to unchanged app APK
SHA-256 `f5c5fbcfb78568c28e41b8389981d4f64f577d6bca49043217de448029e8d01a`.
ARM runtime, full linked source/license review and release-artifact acceptance remain separate; none of the ten
current-production-AAR review items is closed by testing this different candidate.

**Current-source update — September 30:** after the functional audit the owner chose to retain
Jellyfin FFmpeg. Version `1.9.0+1` is restored in Gradle, the catalog, release lock and custom
audio renderer. The native ledger once again includes its exact AAR with review-required status;
there is no Jellyfin exclusion. See `FFMPEG_REMOVAL_REVIEW.md` for the removal experiment and
restoration verification. All four native owner reviews, linked-library licensing and the ten
LibVLC advisory items remain open. Restoring functionality is not security/license clearance;
prepare the applicable source/distribution materials in `SOURCE_DISTRIBUTION.md`.

**Historical pre-remediation review — not current package identity.** The application was then on
LibVLC **3.7.2**. Candidate 3.7.6 passed builds but repeatedly failed confirmed playback after an HTTP
error on the API 36.1 phone; the same four cases pass after returning to 3.7.2. The candidate
is rejected, and its artifacts/results must not be mistaken for the accepted build.

Exact FFmpeg commit queries for both the current 8.1 and candidate 8.1.2 returned the same
11 OSV matches. Two are outside published build configuration; nine remain unresolved. The
current 8.1 build also needs review of the official MagicYUV advisory fixed in 8.1.2, giving
**ten unresolved native review items**. No malicious media reproduction was run. These are
advisory/build matches, not demonstrated IdealPlayer exploits. Maven no-match cannot clear them.

## Change and provenance

The historical dependency catalog and release runtime lock selected **3.7.2** after a targeted
update and rollback of the incompatible 3.7.6 candidate. The current catalog selects the pinned
`.2` remediation above. The candidate requires compile SDK 36, which the
project already uses; metadata compatibility alone did not establish runtime compatibility.
The 4.0 early-access line was not adopted.

| Component | Exact source/build identity | Result |
|---|---|---|
| Jellyfin Media3 FFmpeg `1.9.0+1` (unchanged) | FFmpeg `37c90f55d8b6c3948c79449b04755527b4ae1351`; AndroidX media `7cc1056f840ce226598d3b990d4a6f7cd17e2831` | Audio-only build; exact FFmpeg commit query returned no matches |
| LibVLC `3.7.2` (retained) | libvlcjni `f6d8607210adba08f504e4b065f18620ba652de6`; VLC `4c608da16c33560821be7e5c1ad4e34bf5a65398` plus Android patches; FFmpeg 8.1 | Retained; embedded FFmpeg advisory review remains open |
| LibVLC `3.7.6` (rejected candidate) | libvlcjni `c0cc8ce6443dcb09be9b43c7b7a3ed01e33cb3ac`; VLC `66455a98c8c515796b4a192acaa125c5d68c76c8` plus Android patches | Core commit query returned no matches; not clearance of bundled libraries |
| FFmpeg inside candidate LibVLC `3.7.6` | Release tarball 8.1.2; upstream tag commit `38b88335f99e76ed89ff3c93f877fdefce736c13`, plus VLC contrib patches | 11 OSV matches; review below |

Current FFmpeg 8.1 tag commit: `9047fa1b084f76b1b4d065af2d743df1b40dfb56`. Both exact
commit responses completed without pagination and returned the same eleven IDs below.

The VLC core comparison contains 606 commits (all seven pages retained). The published Android
scripts apply patches using `git am`, so binary version suffixes need not resolve as public core
commits. The candidate's FFmpeg `rules.mak` retains a git hash but its active download/build targets select the
**8.1.2 release tarball**, not that hash. The listed contrib patches do not provide the eleven
advisory fixes below. This is source/build-chain mapping, not a reproducible-build attestation.

The newer core contains stream/subtitle boundary fixes, and FFmpeg's official security page lists
CVE-2026-8461 and CVE-2026-30999 fixes in 8.1.2. This is an incremental improvement, not a reason
to suppress the remaining matches. Upstream also changed font configuration; native caption
regression testing was included alongside playback/error/log-privacy testing. The candidate
remains rejected because error recovery failed, even after its separate release race was fixed.

Artifact SHA-256 (candidate hashes identify rejected artifacts):

- Jellyfin AAR: `dfc726c8bc9d9db02e15b160f886a03bdd6dd51e88ba2de89aa74caf5e8cd181`.
- Retained LibVLC 3.7.2 AAR: `d320af15ec9ff7715db2c2506c9858b0df6d97aaae40fb84f74439bd26178367`.
- Candidate LibVLC 3.7.6 AAR: `6b438ab75eb3b307d9699f4594c043f46b0a9a697521bd03729c02c0a400eb8a`.
- Candidate arm64 `libvlc.so`: `31722fe7fa55a0fbe643ad6b4203f4726bbd89c55ca00ff7945b0619de9fabef`.

The new AAR download matched Maven Central's published SHA-1. SHA-256 above was computed locally;
the repository did not publish an accessible `.sha256` sidecar. A checksum is not a signature.

## Jellyfin audio extension scope

The exact source enables FLAC, ALAC, PCM mu-law/A-law, MP3, AAC, AC-3, E-AC-3, DTS, MLP and
TrueHD decoders. Binary identification strings also include AAC LATM. Its build uses
`--disable-everything`, disables avformat/avfilter/video scaling/Vulkan, then enables the selected
audio decoders and swresample. Video, demuxer, filter and AAC **encoder** issues must not be
assigned to this audio decoder merely because its version string begins with FFmpeg 6.

A bounded review of the official security page (git master through the 6.x sections; 88 distinct
patches retained) found the following shared-code cases requiring more than codec-name filtering:

- CVE-2024-7272: swresample fix `9903ba28c28ab18dc7b7b6fb8571cc8b5caae1a6` is an ancestor
  of the selected commit (comparison: ahead 2,075, behind 0).
- CVE-2022-48434: threading fix `cc867f2c09d2b69cee8a0eccd62aff002cbbfe11` is an ancestor
  (ahead 2,164, behind 0).
- CVE-2024-31578: the advisory's Vulkan hardware-frame failed-initialization path is outside the
  configured build (`--disable-vulkan`); the exact audio JNI invokes no hardware-frame/device API.
  This is a path/configuration exclusion, not a claim that the general source was patched.

The selected commit is 120 commits ahead of 6.0.1, not vanilla 6.0.1. Its OSV query returned no
matches. Neither the bounded patch review nor that response establishes absence of vulnerabilities.

## LibVLC FFmpeg matches

`REVIEW_REQUIRED` means the release gate remains open until a verified fix/backport or an
exact-build non-applicability proof is available. Matching binary names indicate included code;
they do not establish that the application reaches every vulnerable operation.

| Advisory | Relevant path / local evidence | Disposition |
|---|---|---|
| [CVE-2026-64830](https://osv.dev/vulnerability/CVE-2026-64830) | VobSub demuxer, `libavformat/mpeg.c`; `ff_vobsub_demuxer` present | REVIEW_REQUIRED |
| [CVE-2026-64832](https://osv.dev/vulnerability/CVE-2026-64832) | NVDEC lifetime path; no NVDEC identifier found in the inspected Android libraries, but absence of strings alone is insufficient proof | REVIEW_REQUIRED: platform/build exclusion still needs proof |
| [CVE-2026-64835](https://osv.dev/vulnerability/CVE-2026-64835) | ADX decoder channel-state update; `ff_adpcm_adx_decoder` present | REVIEW_REQUIRED |
| [CVE-2026-65703](https://osv.dev/vulnerability/CVE-2026-65703) | TDSC decoder; `ff_tdsc_decoder` present | REVIEW_REQUIRED |
| [CVE-2026-65704](https://osv.dev/vulnerability/CVE-2026-65704) | TY demuxer negative packet size; TY, Shorten and concat demuxer names present | REVIEW_REQUIRED: disabling concat **protocol** does not exclude concat **demuxer** |
| [CVE-2026-65705](https://osv.dev/vulnerability/CVE-2026-65705) | `vf_floodfill`; build disables avfilter and filters | EXCLUDED_BY_PUBLISHED_CONFIGURATION |
| [CVE-2026-66036](https://osv.dev/vulnerability/CVE-2026-66036) | `vf_hqdn3d`; build disables avfilter and filters | EXCLUDED_BY_PUBLISHED_CONFIGURATION |
| [CVE-2026-66037](https://osv.dev/vulnerability/CVE-2026-66037) | IAMF demuxer allocation; `ff_iamf_demuxer` present | REVIEW_REQUIRED |
| [CVE-2026-66038](https://osv.dev/vulnerability/CVE-2026-66038) | LCL incomplete frame initialization; `ff_mszh_decoder` / `ff_zlib_decoder` present | REVIEW_REQUIRED |
| [CVE-2026-66039](https://osv.dev/vulnerability/CVE-2026-66039) | MACE sample-count arithmetic; `ff_mace6_decoder` present | REVIEW_REQUIRED |
| [CVE-2026-66040](https://osv.dev/vulnerability/CVE-2026-66040) | PNG/APNG encoding; both encoder names present despite optional source flags disabling encoders | REVIEW_REQUIRED: app encoding reachability not established |

These identification strings were checked in both versions and all four AAR ABIs (arm64-v8a, armeabi-v7a, x86,
x86_64), not only one platform. The two configuration exclusions are narrower than an independently
reproduced binary build. Do not extrapolate the Jellyfin audio-only restrictions to LibVLC.

The official security page provides additional information beyond the OSV match list:

- **CVE-2026-8461: REVIEW_REQUIRED for retained 8.1.** The 8.1.2 section lists three MagicYUV
  decoder corrections; `ff_magicyuv_decoder` is present in the retained arm64 library. A fix or
  exact-build non-applicability proof is still required. The rejected candidate cannot serve as
  remediation of the current artifact.
- **CVE-2026-30999: EXCLUDED_BY_BUILD_SCOPE.** The inspected fix changes `tools/zmqsend.c`;
  the VLC cross-build disables programs and installs libraries/headers, not this CLI tool.

## Native license inventory — confirmed package declarations

On 2026-09-28, the resolved Gradle-cache POMs and AARs were inspected directly. These are
publisher-declared package licenses, not a completed review of the embedded native libraries
or a determination of the application's distribution obligations.

| Resolved coordinate | POM declaration | AAR SHA-256 | POM SHA-256 |
|---|---|---|---|
| `org.videolan.android:libvlc-all:3.7.2` | GNU Lesser General Public License, version 2.1 | `d320af15ec9ff7715db2c2506c9858b0df6d97aaae40fb84f74439bd26178367` | `f28f2ac34b7f8ed0859813eef52aeb6ffa19ab1cdea0ae501cc96e5f861a22be` |
| `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | GNU General Public License v3.0 | `dfc726c8bc9d9db02e15b160f886a03bdd6dd51e88ba2de89aa74caf5e8cd181` | `b6e0da47b95716e304f34ed72be46068a3c6adef69a4e0901053045a682eedfd` |

The Jellyfin package must not be classified as Apache-2.0 merely because it extends Media3,
or as LGPL merely because another FFmpeg build uses that license. Its declared GPL v3.0 is a
specific unresolved release consideration. Exact source/build configuration, linked components,
required notices and the source distribution mechanism still need review for both artifacts.
The Maven SBOM and POM declarations alone do not close G2. No license is changed or waived here.

## Exact packaged native-byte inventory — September 28–30

`scripts/inventory_native_libraries.py` matches every `base/lib/<abi>/*.so` entry in the exact
AAB to an AAR belonging to the resolved release SBOM, using uncompressed size and SHA-256.
Missing matches fail; duplicate matching owners remain visible. Unsupported feature-module native
entries, duplicate/unsafe ZIP paths and oversized entries fail closed. CI retains the report.

`build/phase-g-continuation-2026-09-28/native-inventory.json` inventories **18 libraries, zero
unmatched**, for AAB SHA-256 `448051a31e158730d75b5cb942dc90e7e68861c35825468401a08e39d57e41cb`:

- `androidx.datastore:datastore-core-android:1.2.1`
- `androidx.graphics:graphics-path:1.0.1`
- `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1`
- `org.videolan.android:libvlc-all:3.7.2`

This is retained-artifact provenance, not a new current release bundle, CVE clearance or complete
linked-component licensing review. In particular, an AAR's package license does not establish
`libc++_shared.so`'s own license. Eight inventory cases are included in the passing 46-case Python
suite (`build/phase-g-continuation-2026-09-28/python-tests.log`).

The retained upstream check found no stable LibVLC release newer than the rejected 3.7.6.
FFmpeg's Android-target NVDEC exclusion cannot be assumed for VLC: its inspected recipe targets
Linux. `upstream-review.json` records the source hashes; none of the ten review items is waived.

## Remaining release work

September 30 publisher metadata read: [Maven Central's LibVLC version list](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/maven-metadata.xml)
still lists **3.7.6** as the newest stable version; **4.0.0-eap29** is an early-access release.
No newer stable drop-in replacement was identified. This was a metadata read, not a new audit,
dependency update or runtime verification. The rejected candidate and ten open findings remain
unchanged. Completing this part requires verified upstream fixes/backports or exact-build
applicability evidence, plus the separate source/license distribution review; it cannot be
marked complete merely because final tests are deferred.

### Recorded native review gate — September 30 implementation (executed October 3)

`scripts/native_review.json` records the four exact inventoried AAR identities and the ten
existing unresolved LibVLC advisory items. `scripts/check_native_review.py` binds the inventory
to the supplied AAB/SBOM hashes, requires a review for every possible native owner, and checks
separate security and linked-component license decisions. Version labels alone cannot reuse a
review for changed AAR bytes. Completed decisions and finding resolutions require nonempty,
hash-matching evidence files inside the repository; open findings still block a reviewed component.

All four component reviews remain open. This does not add newly discovered vulnerabilities to
AndroidX or Jellyfin: their previous inventory/bounded research is not a completed security and
linked-component distribution review. The ten recorded findings are unchanged. Existing published
configuration exclusions remain documented above and are not converted into new open findings.

CI now runs this gate after build/artifact diagnostics and before the unconditional evidence
uploads. With the current ledger it is intended to return `REVIEW_REQUIRED` and fail the verify
job; a green Maven scan/native inventory is insufficient for release readiness. Build artifacts
and the pending-review report are still retained. The separate emulator jobs remain independent.
Do not remove findings or mark records reviewed to make CI green; resolve them with exact-build
evidence. The script checks recorded decisions, not the correctness or completeness of their
research, and performs no fresh advisory scan or legal assessment.

The current nine native-review regression cases are included in the passing 66-case Python suite.
The October 3 exact-AAB gate returns REVIEW_REQUIRED as intended. Actual remote workflow execution
and the correctness/completeness of the substantive native reviews remain open.

1. Resolve the ten open review items using a stable upstream artifact containing the fixes, reviewed
   backports with a reproducible build, or specific applicability evidence. Keep the gate open
   until then; changing an OSV allowlist or merely suppressing decoder names is not remediation.
2. Complete the native third-party license/source-offer inventory. The AAR's LGPL-2.1 POM and
   license switches in source scripts do not alone establish all linked component obligations.
3. Finish remaining G4 runtime and clean JDK 17 G6 checks, then refresh the frozen upload artifact.
   G5's representative recorded AAB smoke passes; playback/caption success cannot clear advisories.

## Retained evidence and primary sources

Local evidence: `build/phase-g-native-2026-09-25/upstream/` contains exact source files, paginated
comparisons, raw OSV request/response, all eleven advisory JSON records and fix patches,
`native-match-patches.json`, and per-ABI `vlc376-binary-evidence.json`. These ignored research
files are local evidence, not committed source. September 26 adds the retained 8.1 commit/query/response; September 28 adds the retained AAR
per-ABI evidence. The final status binds these files and their hashes.

- [Published LibVLC 3.7.6 AAR](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.6/).
- [Official Android release build script](https://code.videolan.org/videolan/vlc-android/-/blob/libvlc-3.7.6/buildsystem/compile.sh).
- [Pinned core and Android patch application](https://code.videolan.org/videolan/libvlcjni/-/blob/c0cc8ce6443dcb09be9b43c7b7a3ed01e33cb3ac/buildsystem/get-vlc.sh).
- [Exact VLC FFmpeg recipe](https://github.com/videolan/vlc/blob/66455a98c8c515796b4a192acaa125c5d68c76c8/contrib/src/ffmpeg/rules.mak).
- [Jellyfin release submodules](https://github.com/jellyfin/jellyfin-androidx-media/tree/v1.9.0%2B1).
- [Exact audio extension build options](https://github.com/androidx/media/blob/7cc1056f840ce226598d3b990d4a6f7cd17e2831/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh).
- [FFmpeg security fixes](https://ffmpeg.org/security.html).
- [OSV commit-query contract](https://google.github.io/osv.dev/post-v1-query/).
