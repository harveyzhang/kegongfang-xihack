#!/bin/sh
# Restore only into a new isolated project. This never deletes or overwrites an existing volume.
set -eu
test "${1:-}" = --confirm-new-target || { echo 'Usage: restore.sh --confirm-new-target /absolute/backup-directory' >&2; exit 2; }
project=${KGF_PROJECT_NAME:-}
case "$project" in kegongfang-linux-restore-[a-z0-9]*) ;; *) echo 'Use a new kegongfang-linux-restore-* project' >&2; exit 2 ;; esac
case "$project" in *[!a-z0-9-]*) exit 2 ;; esac
source=${2:-}
case "$source" in /*) ;; *) exit 2 ;; esac
test -f "$source/COMPLETE" && test -f "$source/SHA256SUMS" || { echo 'Backup is incomplete' >&2; exit 2; }
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
helper=${KGF_BACKUP_IMAGE:-alpine:3.22}
(cd "$source" && sha256sum -c SHA256SUMS)
"$dir/compose.sh" config --quiet
docker image inspect "$helper" >/dev/null
for volume in mysql-data minio-data redis-data; do
  if docker volume inspect "${project}_${volume}" >/dev/null 2>&1; then
    echo 'Refusing restore: target volume already exists' >&2; exit 2
  fi
done
"$dir/compose.sh" create mysql redis minio
for volume in minio-data redis-data; do
  docker run --rm --network none --memory 128m --cpus 1 \
    --mount "type=volume,src=${project}_${volume},dst=/target" \
    --mount "type=bind,src=$source,dst=/backup,readonly" \
    "$helper" sh -eu -c 'tar -C /target -xzf "/backup/$1.tar.gz"' sh "$volume"
done
"$dir/compose.sh" start mysql redis minio
attempt=0
until printf 'SELECT 1;\n' | "$dir/db.sh" >/dev/null 2>&1; do
  attempt=$((attempt + 1))
  test "$attempt" -lt 60 || { echo 'Restore target MySQL did not become ready' >&2; exit 2; }
  sleep 2
done
tables=$(printf "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='kegongfang';\n" | "$dir/db.sh")
test "$tables" = 0 || { echo 'Refusing import: target database is not empty' >&2; exit 2; }
"$dir/db.sh" < "$source/database.sql"
echo 'Restored into isolated volumes. Backend, public ingress and supplier tasks remain stopped pending readback verification.'
