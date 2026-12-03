#!/usr/bin/env bash
set -euo pipefail

# T1/T2 acceptance harness. Unit mode is safe and offline. Live mode performs
# one public read-only health check, then prints the manual evidence boundary.
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
MODE="unit"
for arg in "$@"; do
  case "$arg" in
    --unit) MODE="unit" ;;
    --live) MODE="live" ;;
    *) echo "unknown option: $arg" >&2; exit 2 ;;
  esac
done

UNIT_TESTS="OrderServiceTest,CourseLifecycleTest,KitServiceTest,MediaAssetServiceTest,T1T2AcceptanceMatrixTest"
run_unit() {
  cd "$ROOT"
  mvn -Pdev -pl ruoyi-modules/ruoyi-kgf-biz -am \
    -DskipTests=false -Dtest="$UNIT_TESTS" \
    -Dsurefire.failIfNoSpecifiedTests=false test
}

if [[ "$MODE" == "unit" ]]; then
  run_unit
  echo "T1/T2 unit gate: PASS"
  echo "Live evidence remains manual; see docs/testing/t1-t2-acceptance.md"
  exit 0
fi

: "${KGF_ACCEPTANCE_BASE_URL:?set KGF_ACCEPTANCE_BASE_URL for live mode}"
BASE="${KGF_ACCEPTANCE_BASE_URL%/}"
PING="$(curl --fail --silent --show-error --max-time 10 "$BASE/kgf/public/ping")"
if [[ "$PING" != *"kgf-ok"* ]]; then
  echo "public ping did not return kgf-ok; live acceptance stopped" >&2
  exit 4
fi
printf '%s\n' "public ping: PASS ($BASE)"
printf '%s\n' "No generation, deletion, database migration, supplier call, or upload was performed."
printf '%s\n' "Run the six manual steps in docs/testing/t1-t2-acceptance.md in an isolated demo tenant and save evidence outside the repository."
