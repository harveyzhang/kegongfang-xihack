#!/bin/sh
set -eu
test "${1:-}" = --confirm-public || { echo 'Usage: publish.sh --confirm-public (after HTTPS/bucket/business acceptance)' >&2; exit 2; }
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
# A fresh gate is required on every supported publication attempt, not the previous exit-zero container.
"$dir/compose.sh" --profile tunnel up --no-deps --force-recreate --abort-on-container-exit --exit-code-from publish-gate publish-gate
"$dir/compose.sh" --profile tunnel up -d --no-build cloudflared
