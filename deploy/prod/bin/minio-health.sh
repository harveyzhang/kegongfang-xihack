#!/bin/bash
# The selected MinIO image has Bash but no curl/wget; use a bounded HTTP readiness probe.
set -eu
exec 3<>/dev/tcp/127.0.0.1/9000
printf 'GET /minio/health/ready HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n' >&3
IFS=' ' read -r -t 3 protocol code remainder <&3
exec 3<&-
exec 3>&-
test "$code" = 200
