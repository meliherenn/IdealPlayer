#!/usr/bin/env bash
set -euo pipefail

report_path="${1:-app/build/reports/lint-results-debug.txt}"
warning_budget="${LINT_WARNING_BUDGET:-129}"

if [[ ! -f "$report_path" ]]; then
  echo "Lint report not found: $report_path" >&2
  exit 1
fi

summary_line="$(awk '/[0-9]+ errors?, [0-9]+ warnings?/{line=$0} END{print line}' "$report_path")"
warning_count="$(awk '{for (field = 1; field <= NF; field++) {token = $field; gsub(/,/, "", token); if (token ~ /^warnings?$/) print $(field - 1)}}' <<<"$summary_line")"
error_count="$(awk '{for (field = 1; field <= NF; field++) {token = $field; gsub(/,/, "", token); if (token ~ /^errors?$/) print $(field - 1)}}' <<<"$summary_line")"

warning_count="${warning_count//[^0-9]/}"
error_count="${error_count//[^0-9]/}"

if [[ -z "$warning_count" || -z "$error_count" ]]; then
  echo "Unable to parse lint summary from: $summary_line" >&2
  exit 1
fi

if (( error_count > 0 )); then
  echo "Lint reports $error_count error(s)." >&2
  exit 1
fi

if (( warning_count > warning_budget )); then
  echo "Lint warning budget exceeded: $warning_count > $warning_budget" >&2
  exit 1
fi

echo "Lint warning budget passed: $warning_count <= $warning_budget"
