#!/bin/sh
set -eu
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec "$dir/compose.sh" exec -T mysql sh -eu -c '
  export MYSQL_PWD=$(cat /run/secrets/KGF_DB_PASSWORD)
  exec mysql --default-character-set=utf8mb4 --batch --skip-column-names -ukgf -Dkegongfang "$@"
' sh "$@"
