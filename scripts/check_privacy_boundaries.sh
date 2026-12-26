#!/usr/bin/env bash
set -euo pipefail

source_root="app/src/main/java"

declare -a forbidden_patterns=(
  'navArgument\("(url|streamUrl|epgUrl|password|username|serverUrl)"'
  'SavedStateHandle.*(url|streamUrl|epgUrl|password|username|serverUrl)'
  'savedStateHandle.*(url|streamUrl|epgUrl|password|username|serverUrl)'
  'const val KEY_.*(URL|PASSWORD|USERNAME|SERVER_URL)'
  'Timber\.[a-z]+\([^\n]*(password|username)'
  'Timber(\.tag\([^)]*\))?\.[a-z]+\((e|error|throwable|exception),'
  '(localizedMessage|cause\?\.message).*append'
)

for pattern in "${forbidden_patterns[@]}"; do
  # Report locations only: a failed privacy check must not copy a secret into CI logs.
  if locations="$(rg -n --ignore-case "$pattern" "$source_root" | cut -d: -f1,2)"; then
    printf '%s\n' "$locations"
    echo "Privacy boundary violation matched: $pattern" >&2
    exit 1
  fi
done

if locations="$(rg -n 'console\.(error|warn|log|debug)\([^;]*(,\s*(e|error|exception|payload|body|envelope|claim|key|secret)\s*\)|JSON\.stringify\((payload|body|envelope))' \
    web/remote-setup/app.js web/remote-setup/crypto.js netlify/lib/pairing-core.mjs netlify/lib/blobs-store.mjs netlify/functions/open-pairing.mjs netlify/functions/pairings.mjs netlify/functions/purge-pairings.mjs | cut -d: -f1,2)"; then
  printf '%s\n' "$locations"
  echo "Companion/Netlify diagnostics must not log raw errors, keys, claims, or credential payloads" >&2
  exit 1
fi

player_route="$(rg 'const val PLAYER = ' "$source_root/com/idealplayer/app/ui/navigation/Navigation.kt")"
if [[ "$player_route" == *"url"* || "$player_route" == *"title"* ]]; then
  echo "Player route contains mutable or sensitive playback data: $player_route" >&2
  exit 1
fi

echo "Privacy boundaries passed: ID-only routes/work inputs and Android/companion/edge logging patterns"
