#!/bin/sh
# Consistent write-stop backup of this Compose project only. No volume deletion.
set -eu
test "${1:-}" = --confirm-stop-writes || { echo 'Usage: backup.sh --confirm-stop-writes /absolute/empty/backup-directory' >&2; exit 2; }
dest=${2:-}
case "$dest" in /*) ;; *) echo 'Backup destination must be absolute' >&2; exit 2 ;; esac
test ! -e "$dest" || { echo 'Refusing to overwrite backup destination' >&2; exit 2; }
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
project=${KGF_PROJECT_NAME:-kegongfang-linux}
helper=${KGF_BACKUP_IMAGE:-alpine:3.22}
# Resolve prerequisites before interrupting writes; never pull a helper during downtime.
command -v python3 >/dev/null || { echo 'Python 3 is required before backup' >&2; exit 2; }
"$dir/compose.sh" config --quiet
docker image inspect "$helper" >/dev/null
umask 077
mkdir -p "$dest"
running=$("$dir/compose.sh" --profile tunnel ps --status running --services)
resume() {
  # Data health first, then application health, then ingress. Never resume writes past a failed gate.
  for service in mysql redis minio backend nginx cloudflared; do
    if printf '%s\n' "$running" | grep -qx "$service"; then
      if ! "$dir/wait-service.sh" --start "$service" 120; then
        echo "Runtime recovery stopped at $service; no later stages will start. Inspect health and perform manual recovery." >&2
        return 1
      fi
    fi
  done
}
finish() {
  backup_exit=$?
  trap - EXIT HUP INT TERM
  if ! resume; then
    test "$backup_exit" -ne 0 || backup_exit=1
  fi
  exit "$backup_exit"
}
trap finish EXIT
trap 'exit 130' HUP INT TERM
"$dir/compose.sh" --profile tunnel stop cloudflared nginx backend
"$dir/compose.sh" exec -T mysql sh -eu -c '
  export MYSQL_PWD=$(cat /run/secrets/KGF_DB_PASSWORD)
  exec mysqldump -ukgf --single-transaction --routines --triggers --events --no-tablespaces --set-gtid-purged=OFF --default-character-set=utf8mb4 kegongfang
' > "$dest/database.sql"
test -s "$dest/database.sql"
"$dir/compose.sh" exec -T redis sh -eu -c 'REDISCLI_AUTH=$(cat /run/secrets/KGF_REDIS_PASSWORD) redis-cli SAVE' >/dev/null
"$dir/compose.sh" stop redis minio
for volume in minio-data redis-data; do
  docker run --rm --network none --memory 128m --cpus 1 \
    --mount "type=volume,src=${project}_${volume},dst=/source,readonly" \
    --mount "type=bind,src=$dest,dst=/backup" \
    "$helper" sh -eu -c 'tar -C /source -czf "/backup/$1.tar.gz" .' sh "$volume"
done
"$dir/compose.sh" config --images > "$dest/images.txt"
"$dir/compose.sh" images --format json > "$dest/images.json"
cp "$dir/../compose.yml" "$dir/../nginx.conf" "$dir/../media.conf.template" "$dest/"
(cd "$dest" && sha256sum database.sql minio-data.tar.gz redis-data.tar.gz images.txt images.json compose.yml nginx.conf media.conf.template > SHA256SUMS)
printf 'Complete write-stop backup; contains sensitive database/object data. Encrypt and copy to protected off-host storage.\n' > "$dest/COMPLETE"
echo 'Backup completed. Existing running services will be resumed; keys remain separately managed.'
