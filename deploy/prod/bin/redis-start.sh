#!/bin/sh
set -eu
umask 077
password=$(cat /run/secrets/KGF_REDIS_PASSWORD)
case "$password" in ''|*[!A-Za-z0-9_-]*) echo 'Redis secret must use nonempty base64url characters' >&2; exit 2 ;; esac
test "${#password}" -ge 32 || { echo 'Redis secret must be at least 32 characters' >&2; exit 2; }
{
  printf 'bind 0.0.0.0\nprotected-mode yes\ndir /data\nappendonly yes\nappendfsync everysec\n'
  printf 'maxmemory 64mb\nmaxmemory-policy noeviction\nmaxclients 100\n'
  printf 'requirepass %s\n' "$password"
} > /tmp/kgf-redis.conf
unset password
exec redis-server /tmp/kgf-redis.conf
