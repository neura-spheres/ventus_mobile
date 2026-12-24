#!/bin/bash
# release-plan.test.sh
# Proves release-plan refuses a version at or below a published v tag, accepts one above it on either
# channel, and fails closed on a tag it can't read. Needs Node 24 for android-version.ts; touches no network.
set -euo pipefail
if [ "${1:-}" = "--help" ] || [ "${1:-}" = "-h" ]; then
  sed -n '2,4p' "$0" | sed 's/^# \{0,1\}//'
  exit 0
fi
plan="$(cd "$(dirname "$0")" && pwd)/release-plan"
published="0.2.47 1.0.2 1.0.3"
failed=0
refuses() {
  if "$plan" "$1" --published "$2" ${3:+"$3"} > /dev/null 2>&1; then echo "FAILED: $1 over '$2' ${3:-} was planned"; failed=1; else echo "ok: $1 over '$2' ${3:-} is refused"; fi
}
plans() {
  local output
  if output="$("$plan" "$1" --published "$2" ${4:+"$4"} 2>&1)" && grep -qx "$3" <<<"$output"; then echo "ok: $1 over '$2' plans $3"; else echo "FAILED: $1 over '$2' gave: $output"; failed=1; fi
}
refuses 0.2.51-pre.6 "$published"
refuses 1.0.3 "$published"
refuses 1.0.3-pre.4 "$published"
refuses 1.0.4 "1.0.3 not-a-version"
plans 1.0.4 "$published" "code=100004999"
plans 1.1.0-pre.1 "$published" "tag=v1.1.0-pre.1"
plans 1.1.0 "$published" "published=1.0.3"
plans 0.2.48 "" "published=none"
plans 1.0.3 "$published" "tag=v1.0.3" --replace
refuses 1.0.2 "$published" --replace
refuses 1.0.4 "$published" --replace
if "$plan" --published "" > /dev/null 2>&1; then echo "ok: version.env's VENTUS_VERSION plans"; else echo "FAILED: version.env's VENTUS_VERSION was refused"; failed=1; fi
[ "$failed" = 0 ] && echo "all release-plan checks passed" || { echo "release-plan failed its checks"; exit 1; }
