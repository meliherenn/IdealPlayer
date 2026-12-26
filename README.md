<div align="center">
  <img src="idealplayer-logo.png" width="180" alt="IdealPlayer logo">
  <h1>IdealPlayer</h1>
  <p>Android mobile and Android TV player for user-provided IPTV playlists and streams.</p>
</div>

## Project status

IdealPlayer is a Kotlin/Jetpack Compose portfolio project with separate mobile and TV navigation,
M3U/M3U8 and Xtream input, XMLTV EPG support, Media3 playback, and LibVLC fallback.

The repository does not bundle channels, playlists, provider directories, stream URLs, accounts, or
copyrighted media. Users are responsible for supplying content they are authorized to access.

The app version is kept in [`version.properties`](version.properties). Android configuration: min SDK 26, compile/target
SDK 36, Java 17.

## Features

- User-provided M3U/M3U8 URLs, local playlist documents, and Xtream credentials.
- Live channels, movies, series, favorites, watch history, search, and continue watching.
- Accent- and Turkish-case-insensitive search (stored folded search keys, so "turk" finds "TÜRK").
- Per-playlist category hiding and ordering for Live TV, movies and series.
- Xtream account panel (status, expiry, active/allowed connections, server time zone) with an
  expiry notice, and a configurable catch-up time base (UTC, provider zone or manual offset).
- Mobile/TV timeline guide, XMLTV parsing, EPG channel matching, catch-up routing, and network-constrained synchronization.
- Bounded movie-poster recovery from Xtream VOD metadata and optional TMDB enrichment.
- Media3/ExoPlayer primary engine with automatic LibVLC recovery and privacy-safe per-stream engine profiles.
- M3U request-header compatibility for `EXTVLCOPT`, `EXTHTTP`, `KODIPROP`, and pipe-suffixed headers.
- Privacy-safe playback diagnostics on mobile and TV, with a copyable support report.
- Audio/subtitle track selection, playback speed, quality policy, and aspect ratio controls.
- Mobile gestures, edge-to-edge player UI, orientation handling, and Picture-in-Picture.
- Android TV launcher, D-pad navigation, explicit focus treatment, and TV player overlays.
- Android TV home screen "Watch Next" cards for unfinished movies/episodes (deep link to the detail
  screen; removed when finished, when the feature is off or under a parental lock). Google TV shows
  the row only for apps Google has approved; classic Android TV launchers show it for every app.
- PBKDF2-hashed parental PIN (hash wrapped with an Android Keystore AES-GCM key), lockout behavior,
  and a recovery path when the device's secure key is lost.
- Optional TMDB metadata enrichment when a developer supplies an API key.
- Optional phone-to-TV setup: the TV shows a QR code and the phone sends the playlist end-to-end
  encrypted (`docs/connected-setup-netlify.md`). Enabled in release builds with an explicit flag.

## Architecture

The app is a single Gradle module (`:app`) organized around MVVM and repository boundaries:

```text
com.idealplayer.app
├── core/common       Shared utilities and privacy-safe logging
├── core/model        UI-independent domain models
├── core/database     Room entities, DAOs, migrations, and mappers
├── core/datastore    Preferences DataStore settings
├── core/network      Retrofit APIs and DTOs
├── core/player       Player contract, Media3, LibVLC, retry, and timers
├── core/worker       Hilt WorkManager jobs
├── data/parser       M3U, XMLTV, Xtream, and EPG matching
├── data/repository   Data orchestration and persistence
├── metadata          Optional TMDB lookup/cache
├── di                Hilt configuration
└── ui                Compose screens, ViewModels, mobile/TV navigation
```

Composables render ViewModel state and emit callbacks. Network, parsing, persistence, playback
selection, and synchronization remain outside the UI layer. `PlayerManager` owns player engines;
Composables only attach the active engine to a surface.

## Technology

| Area | Version / implementation |
|---|---|
| Kotlin | 2.2.20 |
| Android Gradle Plugin / Gradle | 8.12.3 / 8.13 |
| Jetpack Compose BOM | 2026.06.01 |
| Hilt | 2.58 / AndroidX Hilt 1.3.0 |
| Room | 2.8.4 |
| DataStore / WorkManager | 1.2.1 / 2.11.2 |
| Retrofit / OkHttp | 3.0.0 / 5.4.0 |
| Media3 / FFmpeg audio decoder | 1.9.4 / 1.9.0+1 |
| LibVLC | 3.7.2 |
| Coroutines | 1.10.2 |

## Setup

Prerequisites:

- Android Studio with Android SDK 36 and build tools installed.
- JDK 17.
- Android SDK path in an untracked `local.properties` file.

Copy the documented settings and replace only what is needed:

```bash
cp local.properties.example local.properties
```

At minimum, set:

```properties
sdk.dir=/absolute/path/to/Android/Sdk
```

The LibVLC fallback engine is a patched, checksum-pinned build that is too large for git history.
Download and verify it once after cloning (Gradle refuses to configure without it):

```bash
bash scripts/fetch_native_artifacts.sh
```

The script reads `gradle/native-artifacts.sha256`, the same list Gradle verifies, and downloads
from the project's GitHub Release unless `IDEALPLAYER_NATIVE_ARTIFACT_BASE_URL` points elsewhere.

`TMDB_API_KEY` is optional. It is compiled into the APK and must not be treated as a server-side
secret; use a backend proxy if the key needs stronger protection.

## Build and verification

```bash
./gradlew clean
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleRelease -PconnectedSetupV2Verified=true
./gradlew :app:bundleRelease :benchmark:assembleBenchmarkRelease -PconnectedSetupV2Verified=true
bash scripts/check_lint_warning_budget.sh
bash scripts/check_privacy_boundaries.sh
bash scripts/check_native_compatibility.sh
bash scripts/check_play_artifact.sh
```

The `release` variant is Play-oriented. Without local signing configuration, Gradle produces an
unsigned release artifact.

For isolated local device checks, `scripts/run_emulator_lab.py` clones only an AVD's hardware
configuration. A successful run deletes its temporary disks and retains configuration, logs and
test evidence. Pass `--keep-disks` to preserve a successful lab for follow-up; failed labs remain
available for diagnosis. Large generated outputs belong under ignored `build/` directories.

For a Play upload bundle:

```bash
./gradlew :app:bundleRelease -PconnectedSetupV2Verified=true
```

The flag includes phone-to-TV setup and belongs in store builds only after the production Netlify
deploy has been verified (`docs/connected-setup-netlify.md`). Without it the feature is left out.

## Release variants

- `debug`: `.debug` application ID suffix and debug logging.
- `release`: minified Play-oriented build used for the Google Play AAB.

## Rebrand installation and data note

IdealPlayer uses the Android application ID `com.idealplayer.app`. Android therefore installs it as
a separate app, not as an update over the former package. Local playlists, settings, watch history,
and other app-private data from the former app are not transferred automatically. This project does
not attempt unsafe, root-dependent, or automatic migration of that data.

## Connected IdealPlayer TV setup

Phone-to-TV setup is an end-to-end encrypted relay on Netlify. The TV shows a QR code and an 8-character
code, the phone page encrypts the playlist for that TV, and the TV asks for confirmation before
saving it. Protocol, limits, deployment and smoke tests are in
[docs/connected-setup-netlify.md](docs/connected-setup-netlify.md); the web page is described in
[web/remote-setup/README.md](web/remote-setup/README.md).

Debug builds have the feature on. Release builds include it only with
`-PconnectedSetupV2Verified=true`, to be passed after the production deploy has been verified. Forks can
point the app at their own deployment in `local.properties`:

```properties
REMOTE_SETUP_API_BASE_URL=https://setup-api.example.com
REMOTE_SETUP_WEB_BASE_URL=https://setup.example.com
```

## Security and privacy notes

- Android backup and device transfer are disabled because the database can contain playlist URLs
  and Xtream credentials.
- Release builds do not plant a Timber log tree. Sensitive URL logs retain only scheme, host, and
  port; Xtream network exceptions are not printed with credential-bearing request data.
- Cleartext HTTP is intentionally permitted for user-supplied legacy IPTV endpoints. HTTPS should
  be preferred; the app cannot safely restrict unknown user domains in a static network policy.
- Room migrations are registered for every schema version and each schema is exported under
  `app/schemas`. There is no destructive migration fallback.

See [PRIVACY.md](PRIVACY.md) before publishing a store listing or hosting optional integrations.

## Quality and release documentation

- [Living quality ledger](docs/QUALITY_LEDGER.md)
- [Current master-plan status and remaining gates](docs/IMPLEMENTATION_PROGRESS.md)
- [Manual QA checklist](docs/MANUAL_QA.md)
- [Release checklist](docs/RELEASE_CHECKLIST.md)

Local unit and synthetic emulator results are recorded with their scope and artifact identity in
the linked status documents. Native security/license review, physical acceptance and the final
Play-delivered candidate remain release gates; emulator passes do not certify those gates.

## Known limitations

- Stream and codec compatibility depends on the device decoder, provider, and network.
- Android TV focus and 10-foot layout require verification on real TV hardware or an emulator.
- Phone-to-TV setup needs the Netlify functions in this repository to be deployed.
- Playlist, stream, Xtream and EPG source fields are stored as versioned AES-GCM envelopes backed
  by Android Keystore. Backups are disabled. Catalog metadata itself is not a SQLCipher-encrypted
  database and a fully compromised device remains outside the protection boundary.
- Dependency and target-SDK policy must be reviewed again before each Play submission.

## Legal notice

IdealPlayer is a media player only. It does not provide, sell, recommend, index, or redistribute
media services or content. Do not use it to access material without permission. The project has no
affiliation with playlist providers, broadcasters, or channel operators.

## License

IdealPlayer's own source code is licensed under the [MIT License](LICENSE).
Bundled dependencies retain their own licenses; the application archive is not an MIT-only
dependency distribution. See [third-party distribution notes](docs/SOURCE_DISTRIBUTION.md)
for native package declarations, source preparation and the release blockers still open.
The Jellyfin FFmpeg audio extension is retained to preserve software audio decoding within Media3,
alongside VLC fallback. Its declared GPLv3 terms remain part of the distribution review; no
closed-source compatibility or complete linked-library license clearance is asserted. See the
[removal experiment and restoration results](docs/FFMPEG_REMOVAL_REVIEW.md).
