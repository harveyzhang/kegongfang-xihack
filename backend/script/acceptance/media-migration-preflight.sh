#!/usr/bin/env bash
set -euo pipefail

# 真人资产迁移前置检查：只读 SQL 文件和 information_schema，绝不执行 DDL。
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
SQL="$ROOT/backend/script/sql/kgf/kgf_006_media_asset.sql"
COMPOSE="$ROOT/deploy/docker-compose.dev.yml"
REQUIRED=(kgf_media_asset kgf_media_consent kgf_media_job kgf_media_audit kgf_course_asset_ref)

[[ -f "$SQL" ]] || { echo "preflight: missing $SQL" >&2; exit 2; }
for table in "${REQUIRED[@]}"; do
  grep -Fq "CREATE TABLE IF NOT EXISTS $table" "$SQL" \
    || { echo "preflight: SQL missing $table" >&2; exit 1; }
done
echo "preflight: SQL covers ${#REQUIRED[@]} required tables"

if ! command -v docker >/dev/null 2>&1; then
  echo "preflight: docker unavailable; database state not checked"
  exit 3
fi

if ! docker compose -f "$COMPOSE" ps --services --status running 2>/dev/null | grep -qx mysql; then
  echo "preflight: mysql container is not running; database state not checked"
  exit 3
fi

if [[ ! -L "$ROOT/deploy/.env" && ! -f "$ROOT/deploy/.env" ]]; then
  echo "preflight: deploy/.env unavailable; database state not checked"
  exit 3
fi

query="SELECT table_name FROM information_schema.tables WHERE table_schema='kegongfang' AND table_name IN ('${REQUIRED[0]}','${REQUIRED[1]}','${REQUIRED[2]}','${REQUIRED[3]}','${REQUIRED[4]}') ORDER BY table_name;"
if ! present="$(docker compose -f "$COMPOSE" exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --protocol=socket -uroot -N -B -e "$1"' sh "$query" 2>/dev/null)"; then
  echo "preflight: database query failed; table state UNKNOWN (no DDL executed)" >&2
  exit 3
fi
missing=0
for table in "${REQUIRED[@]}"; do
  if ! printf '%s\n' "$present" | grep -qx "$table"; then
    echo "preflight: missing table $table"
    missing=$((missing + 1))
  fi
done
if [[ "$missing" -gt 0 ]]; then
  echo "preflight: $missing table(s) missing; migration remains pending (no DDL executed)"
  exit 4
fi
echo "preflight: all required table names exist; schema and HTTP acceptance still require verification"
