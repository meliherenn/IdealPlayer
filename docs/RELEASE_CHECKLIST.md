# Release checklist

Current gate status and the physical test handoff are in
PHASE_I_RELEASE_HANDOFF.md (`docs/archive/PHASE_I_RELEASE_HANDOFF.md`, not in git). An unchecked or blocked gate must
not be inferred to pass from a previous build. Google TV external continuation is disabled for
this release; see PHASE_H_GOOGLE_TV.md (`docs/archive/PHASE_H_GOOGLE_TV.md`, not in git).

## Source and version

- Work from a dedicated release branch with a clean `git status --short`.
- Review all commits and generated Room schema changes.
- Set a monotonically increasing `VERSION_CODE` and intended `VERSION_NAME` in
  `version.properties`.
- Confirm package/application ID is `com.idealplayer.app`.
- Confirm the release notes state that this application installs separately from the former package
  and that Android does not migrate the former app-private data automatically.
- Scan tracked files and history for credentials, keystores, private keys, provider URLs, and user
  playlists.

## Automated verification

The commands below are a build baseline, not complete release acceptance. The latest instruction
defers execution until source fixes settle. At that point run the complete Android CI workflow
on the same clean JDK 17 revision, including Python/web/edge tests, coverage, both lint variants,
Maven and native review gates, exact-artifact checks and the device matrix. Do not infer current
passes from the historical reports. Remaining targeted device cases are listed in
`PHASE_G_RUNTIME_MATRIX.md`.

```bash
./gradlew clean
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleRelease -PconnectedSetupV2Verified=true
./gradlew :app:bundleRelease -PconnectedSetupV2Verified=true
```

- `-PconnectedSetupV2Verified=true` turns phone-to-TV setup on. Pass it only after a person has checked
  the production deploy with the smoke tests in `connected-setup-netlify.md`. Without it the build
  succeeds, prints a warning, and ships **without** the feature.

- Investigate every new lint warning; document intentional cleartext and target-SDK warnings.
- Confirm Room schema export exists and every schema version has a registered migration path.
- Inspect release mapping/native-symbol outputs before archiving them.
- Follow `SOURCE_DISTRIBUTION.md`: retain the owner-selected Jellyfin audio extension and verify
  its exact packaged identity. Prepare required application/component sources, build/relinking
  materials and notices under the applicable terms. No publication is performed by this checklist.
- Resolve `scripts/native_review.json` against the exact packaged AARs with reviewed evidence.
  `check_native_review.py` intentionally blocks readiness while any native security/license review
  is open. An inventoried library or Maven no-match is not a completed native review.
- Verify restored Media3 software audio coverage using `FFMPEG_REMOVAL_REVIEW.md` and the codec
  probe's `requireSoftwareAudioSupport=true` assertions. Do not use the platform-only experiment
  APK as the candidate or equate VLC fallback alone with retained Media3 functionality.

## Signing and artifacts

- Keep signing values outside Git in `local.properties`, environment variables, or CI secrets.
- Back up the keystore and passwords in separate secure locations.
- Verify the release certificate fingerprint before upload.
- Archive the AAB/APK, mapping file, native debug symbols, commit SHA, version, and checksums.
- Upload the `release` AAB to Play internal testing first.

## Store readiness

- Recheck target API, restricted permissions, foreground services, Data safety, privacy policy,
  content rating, target audience, store listing, TV banner/screenshots, and release notes.
- State clearly that the app provides no content and supports user-provided sources only.
- Do not include provider names, copyrighted channel artwork, real credentials, or unlicensed streams
  in screenshots or reviewer instructions.
- Complete [MANUAL_QA.md](MANUAL_QA.md) on phone and TV before promoting beyond internal testing.
