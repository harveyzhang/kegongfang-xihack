#!/bin/sh
set -eu
dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
case "${1:---static}" in
  --static)
    docker compose --env-file /dev/null -f "$dir/compose.yml" config --no-interpolate --quiet
    python3 "$dir/test_deployment.py"
    ;;
  --host)
    test "$(uname -s)" = Linux || { echo 'Host validation requires the target Linux machine' >&2; exit 2; }
    python3 "$dir/preflight.py"
    "$dir/bin/compose.sh" config --quiet
    ;;
  *) echo 'Usage: preflight.sh [--static|--host]' >&2; exit 2 ;;
esac
