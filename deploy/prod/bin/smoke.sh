#!/bin/sh
# Read-only smoke check of the deliberately selected origin; no supplier requests.
set -eu
: "${KGF_ACCEPTANCE_ORIGIN:?Set the exact acceptance origin, such as http://127.0.0.1:8081}"
case "$KGF_ACCEPTANCE_ORIGIN" in http://*|https://*) ;; *) exit 2 ;; esac
origin=${KGF_ACCEPTANCE_ORIGIN%/}
curl --fail --silent --max-time 10 "$origin/healthz" | grep -q frontend-ready
curl --fail --silent --max-time 10 "$origin/prod-api/kgf/public/ping" | grep -q kgf-ok
curl --fail --silent --max-time 10 "$origin/kgf/assets" | grep -qi '<html'
code=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 10 "$origin/prod-api/actuator/health")
test "$code" = 404 || { echo 'Management endpoint unexpectedly exposed' >&2; exit 2; }
echo 'Static/API/deep-link/management-boundary smoke passed. Auth, media signatures, Range and workload acceptance remain required.'
