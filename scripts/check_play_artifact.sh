#!/usr/bin/env bash
set -euo pipefail

scripts_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
if [[ $# -ge 1 ]]; then
  apk_path="$1"
else
  apk_path="$(python3 "$scripts_directory/resolve_apk.py" app/build/outputs/apk/release/output-metadata.json)"
fi
bundle_path="${2:-app/build/outputs/bundle/release/app-release.aab}"

if [[ ! -f "$apk_path" || ! -f "$bundle_path" ]]; then
  echo "Release APK/AAB not found. Build :app:assembleRelease and :app:bundleRelease first." >&2
  exit 1
fi

apkanalyzer_path="$(command -v apkanalyzer || true)"
if [[ -z "$apkanalyzer_path" ]]; then
  android_sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  if [[ -z "$android_sdk_root" && -f local.properties ]]; then
    android_sdk_root="$(sed -n 's/^sdk.dir=//p' local.properties | tail -n 1)"
  fi
  if [[ -n "$android_sdk_root" ]]; then
    apkanalyzer_path="$(find "$android_sdk_root/cmdline-tools" -type f -name apkanalyzer 2>/dev/null | sort | tail -n 1)"
  fi
fi
if [[ -z "$apkanalyzer_path" || ! -x "$apkanalyzer_path" ]]; then
  echo "apkanalyzer is unavailable" >&2
  exit 1
fi

temporary_directory="$(mktemp -d)"
trap 'rm -r "$temporary_directory"' EXIT
"$apkanalyzer_path" manifest print "$apk_path" > "$temporary_directory/apk.xml"
bundletool_path="$(bash "$scripts_directory/ensure_bundletool.sh")"
java -jar "$bundletool_path" validate --bundle="$bundle_path"
java -jar "$bundletool_path" dump manifest --bundle="$bundle_path" --module=base > "$temporary_directory/aab.xml"
python3 "$scripts_directory/check_release_manifest.py" "$temporary_directory/apk.xml" "$temporary_directory/aab.xml"

banner_value="$($apkanalyzer_path resources value \
  --config xhdpi \
  --type mipmap \
  --name ic_banner \
  "$apk_path")"
if [[ -z "$banner_value" ]]; then
  echo "TV launcher banner resource is missing from release APK" >&2
  exit 1
fi
bundle_entries="$(unzip -Z1 "$bundle_path")"
if ! grep -qx 'BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof' <<<"$bundle_entries"; then
  echo "Release AAB does not contain a compiled Baseline Profile" >&2
  exit 1
fi

if [[ "$(unzip -p "$bundle_path" BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof | wc -c)" -eq 0 ]]; then
  echo "Release AAB Baseline Profile is empty" >&2
  exit 1
fi

echo "Play artifact passed: exact APK/AAB manifests, TV banner, Baseline Profile"
sha256sum "$apk_path" "$bundle_path"
echo "Verified APK: $apk_path"
