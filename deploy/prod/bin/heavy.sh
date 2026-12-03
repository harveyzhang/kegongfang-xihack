#!/bin/sh
# FFmpeg/FFprobe and the PDF worker share one process slot in the 4 GiB runtime.
set -eu
test "$#" -gt 0 || exit 2
exec /usr/bin/flock --no-fork --timeout 2 --conflict-exit-code 75 /ruoyi/server/temp/kgf-heavy.lock "$@"
