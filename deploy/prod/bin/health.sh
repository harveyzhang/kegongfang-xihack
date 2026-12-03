#!/bin/sh
set -eu
password=$(cat /run/secrets/KGF_HEALTH_PASSWORD)
case "$password" in ''|*[!A-Za-z0-9_-]*) exit 2 ;; esac
# curl config via stdin keeps credentials out of process arguments and container logs.
printf 'user = "kgf-health:%s"\n' "$password" |
  curl --config - --fail --silent --max-time 4 http://127.0.0.1:8090/actuator/health |
  grep -q '"status"[[:space:]]*:[[:space:]]*"UP"'
