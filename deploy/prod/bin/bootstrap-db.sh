#!/bin/sh
# Explicit fresh-install operation. Never automatically apply SQL on container startup.
set -eu
test "${1:-}" = --confirm-empty-database || { echo 'Usage: bootstrap-db.sh --confirm-empty-database' >&2; exit 2; }
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
root=$(CDPATH= cd -- "$dir/../../.." && pwd)
tables=$(printf "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='kegongfang';\n" | "$dir/db.sh")
test "$tables" = 0 || { echo 'Refusing bootstrap: target database is not empty' >&2; exit 2; }
"$dir/db.sh" < "$root/backend/script/sql/ry_vue_5.X.sql"
for sql in "$root"/backend/script/sql/kgf/kgf_00[1-7]_*.sql; do
  test -f "$sql" || exit 2
  "$dir/db.sh" < "$sql"
done
# Only reached after an empty database was established and populated in this invocation.
# Remove upstream example cloud credentials/configurations; a private MinIO config is mandatory.
printf 'DELETE FROM sys_oss_config;\n' | "$dir/db.sh"
printf "UPDATE sys_user SET status='1' WHERE user_name IN ('test','test1') AND user_id<>1;\n" | "$dir/db.sh"
echo 'Fresh schema installed. Public access remains blocked until administrator password and private OSS are configured.'
