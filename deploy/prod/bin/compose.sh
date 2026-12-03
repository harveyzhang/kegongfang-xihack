#!/bin/sh
# Explicit env-file prevents accidentally loading the development project's .env.
set -eu
dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
project=${KGF_PROJECT_NAME:-kegongfang-linux}
case "$project" in kegongfang-linux|kegongfang-linux-[a-z0-9]*) ;; *) echo 'Refusing non-Linux project name' >&2; exit 2 ;; esac
case "$project" in *[!a-z0-9-]*) exit 2 ;; esac
: "${KGF_PROD_ENV_FILE:?Set absolute path to the nonsecret Linux deployment env file}"
case "$KGF_PROD_ENV_FILE" in /*) ;; *) echo 'Deployment env file must be absolute' >&2; exit 2 ;; esac
test -f "$KGF_PROD_ENV_FILE" || { echo 'Deployment env file does not exist' >&2; exit 2; }
exec docker compose --project-name "$project" --env-file "$KGF_PROD_ENV_FILE" -f "$dir/compose.yml" "$@"
