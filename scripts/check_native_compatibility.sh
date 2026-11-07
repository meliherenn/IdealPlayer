#!/usr/bin/env bash
set -euo pipefail

bundle_path="${1:-app/build/outputs/bundle/release/app-release.aab}"
if [[ ! -f "$bundle_path" ]]; then
  echo "Release bundle not found: $bundle_path" >&2
  exit 1
fi

for command_name in unzip readelf protoc; do
  if ! command -v "$command_name" >/dev/null 2>&1; then
    echo "Required command is unavailable: $command_name" >&2
    exit 1
  fi
done

native_entries="$(unzip -Z1 "$bundle_path" | awk '/^base\/lib\/.*\.so$/')"
if [[ -z "$native_entries" ]]; then
  echo "No native libraries found in $bundle_path" >&2
  exit 1
fi

if ! grep -q '^base/lib/arm64-v8a/' <<<"$native_entries"; then
  echo "Release bundle has no arm64-v8a native libraries" >&2
  exit 1
fi

temporary_directory="$(mktemp -d)"
trap 'rm -r "$temporary_directory"' EXIT
unzip -qq "$bundle_path" 'base/lib/*/*.so' -d "$temporary_directory"

checked_count=0
while IFS= read -r shared_object; do
  [[ -n "$shared_object" ]] || continue
  machine="$(readelf -h "$shared_object" | awk -F: '/Machine:/ {sub(/^[[:space:]]+/, "", $2); print $2}')"
  case "$shared_object" in
    */arm64-v8a/*|*/x86_64/*)
      if [[ "$machine" != *"AArch64"* && "$machine" != *"X86-64"* ]]; then
        echo "Expected a 64-bit ELF but found '$machine': $shared_object" >&2
        exit 1
      fi
      ;;
  esac

  case "$shared_object" in
    */arm64-v8a/*|*/x86_64/*)
      while IFS= read -r alignment; do
        alignment_value=$((alignment))
        if (( alignment_value < 16384 )); then
          echo "64-bit ELF LOAD alignment is below 16 KB ($alignment): $shared_object" >&2
          exit 1
        fi
      done < <(readelf -lW "$shared_object" | awk '$1 == "LOAD" {print $NF}' | sort -u)
      ;;
  esac
  checked_count=$((checked_count + 1))
done < <(find "$temporary_directory/base/lib" -type f -name '*.so' | sort)

# BundleConfig field 2.2 is UncompressNativeLibraries.page_alignment. Enum value 2 is
# PAGE_ALIGNMENT_16K in bundletool's public Config proto.
bundle_config="$(unzip -p "$bundle_path" BundleConfig.pb | protoc --decode_raw)"
if ! grep -A3 '^2 {' <<<"$bundle_config" | grep -q '2: 2'; then
  echo "BundleConfig does not request PAGE_ALIGNMENT_16K" >&2
  exit 1
fi

echo "Native compatibility passed: $checked_count libraries, arm64 present, 16 KB ELF/AAB alignment"
