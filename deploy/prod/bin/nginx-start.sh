#!/bin/sh
set -eu
case "${KGF_MEDIA_HOST:-}" in ''|*[!a-zA-Z0-9.-]*|.*|*..*|*.) echo 'Set a valid media DNS hostname' >&2; exit 2 ;; esac
cp /opt/kgf/nginx.conf /etc/nginx/conf.d/default.conf
envsubst '${KGF_MEDIA_HOST}' < /opt/kgf/media.conf.template > /etc/nginx/conf.d/media.conf
nginx -t -g 'worker_shutdown_timeout 10s;'
test "${1:-}" != --test || exit 0
exec nginx -g 'daemon off; worker_shutdown_timeout 10s;'
