#!/bin/sh
set -eu
test "${SPRING_PROFILES_ACTIVE:-}" = linux || { echo 'Expected isolated linux profile' >&2; exit 2; }
for item in KGF_DB_PASSWORD KGF_REDIS_PASSWORD KGF_JWT_SECRET KGF_LEDGER_PRIVATE_KEY KGF_LEDGER_PUBLIC_KEY KGF_TRACK_SALT KGF_HEALTH_PASSWORD; do
  test -s "/run/secrets/$item" && test -r "/run/secrets/$item" || { echo "Missing readable secret file: $item" >&2; exit 2; }
done
test -w /ruoyi/server/temp && test -w /ruoyi/server/logs || { echo 'Runtime volumes are not writable by uid 10001' >&2; exit 2; }
/usr/bin/ffmpeg -version >/dev/null
/usr/bin/ffprobe -version >/dev/null
exec java -jar /ruoyi/server/app.jar
