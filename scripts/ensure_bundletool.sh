#!/usr/bin/env bash
set -euo pipefail

# Pin both version and bytes; never execute an unchecked download or cached tool.
tool_version=1.18.1
tool_sha256=675786493983787ffa11550bdb7c0715679a44e1643f3ff980a529e9c822595c
tool_path="${BUNDLETOOL_JAR:-build/tools/bundletool-all-${tool_version}.jar}"
if [[ ! -f "$tool_path" ]]; then
  mkdir -p "$(dirname "$tool_path")"
  temporary_file="$(mktemp "${tool_path}.XXXXXX")"
  trap 'rm -f "$temporary_file"' EXIT
  curl --fail --location --retry 3 --connect-timeout 15 --max-time 180 \
    "https://github.com/google/bundletool/releases/download/${tool_version}/bundletool-all-${tool_version}.jar" \
    --output "$temporary_file"
  echo "$tool_sha256  $temporary_file" | sha256sum --check --status
  mv "$temporary_file" "$tool_path"
fi
echo "$tool_sha256  $tool_path" | sha256sum --check --status
printf '%s\n' "$tool_path"
