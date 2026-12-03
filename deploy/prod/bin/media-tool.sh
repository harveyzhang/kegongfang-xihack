#!/bin/sh
set -eu
case "${0##*/}" in
  kgf-ffmpeg) binary=/usr/bin/ffmpeg ;;
  kgf-ffprobe) binary=/usr/bin/ffprobe ;;
  *) exit 2 ;;
esac
# Capability probes do not decode files and must not turn "busy" into "missing tool".
case "${1:-}" in -version) exec "$binary" "$@" ;; esac
exec /usr/local/bin/kgf-heavy "$binary" "$@"
