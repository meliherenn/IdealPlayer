#!/usr/bin/env bash
# Downloads the vendored LibVLC Maven artifact that settings.gradle.kts requires and verifies it
# against gradle/native-artifacts.sha256 (the same list Gradle checks at configuration time).
#
# The artifact is too large for regular git history, so it is published as a GitHub Release
# asset. Override the location with IDEALPLAYER_NATIVE_ARTIFACT_BASE_URL (for example a mirror or
# a local directory served over HTTP). Already present files with the expected checksum are kept.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHECKSUMS="$ROOT/gradle/native-artifacts.sha256"
RELEASE_TAG="${IDEALPLAYER_NATIVE_ARTIFACT_TAG:-libvlc-3.7.2-idealplayer-remediation.8}"
BASE_URL="${IDEALPLAYER_NATIVE_ARTIFACT_BASE_URL:-https://github.com/meliherenn/IdealPlayer/releases/download/$RELEASE_TAG}"

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    else
        shasum -a 256 "$1" | awk '{print $1}'
    fi
}

status=0
while read -r expected path; do
    [[ -z "${expected:-}" || "$expected" == \#* ]] && continue
    target="$ROOT/$path"
    name="$(basename "$path")"

    if [[ -f "$target" && "$(sha256_of "$target")" == "$expected" ]]; then
        echo "ok      $name"
        continue
    fi

    mkdir -p "$(dirname "$target")"
    tmp="$(mktemp "$(dirname "$target")/.${name}.XXXXXX")"
    echo "fetch   $name"
    if ! curl -fsSL --retry 3 --retry-delay 2 -o "$tmp" "$BASE_URL/$name"; then
        rm -f "$tmp"
        echo "error   could not download $BASE_URL/$name" >&2
        status=1
        continue
    fi

    actual="$(sha256_of "$tmp")"
    if [[ "$actual" != "$expected" ]]; then
        rm -f "$tmp"
        echo "error   checksum mismatch for $name (expected $expected, got $actual)" >&2
        status=1
        continue
    fi
    mv -f "$tmp" "$target"
    echo "ok      $name"
done < "$CHECKSUMS"

exit "$status"
