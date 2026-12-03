#!/bin/sh
# Linux deployment uses Python 3 for bounded Docker calls; containers are never replaced.
set -eu
exec python3 - "$0" "$@" <<'PY'
import os
import re
import signal
import subprocess
import sys
import time
from pathlib import Path

args = sys.argv[2:]
start = args[:1] == ["--start"]
if start:
    args = args[1:]
if not 1 <= len(args) <= 2 or args[0] not in {"mysql", "redis", "minio", "backend", "nginx", "cloudflared"}:
    sys.exit("Unknown recovery service; usage: wait-service.sh [--start] SERVICE [TIMEOUT]")
service = args[0]
seconds = args[1] if len(args) == 2 else "120"
if not seconds.isascii() or not seconds.isdecimal() or not 1 <= int(seconds) <= 3600:
    sys.exit("Wait timeout must be a positive integer up to 3600 seconds")
deadline = time.monotonic() + int(seconds)
compose = [str(Path(sys.argv[1]).resolve().with_name("compose.sh")), "--profile", "tunnel"]

def call(command, action):
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise RuntimeError(f"Timed out waiting for {service}")
    try:
        with subprocess.Popen(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                              start_new_session=True) as process:
            try:
                output, _ = process.communicate(timeout=remaining)
            except subprocess.TimeoutExpired:
                # Compose is a Docker CLI child; stop the entire invocation after its deadline.
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                process.communicate()
                raise RuntimeError(f"Timed out during {action} for {service}") from None
    except OSError as error:
        raise RuntimeError(f"Cannot {action} for {service}: {error}") from None
    if process.returncode:
        raise RuntimeError(f"Cannot {action} for {service} (exit {process.returncode})")
    return output.strip()

try:
    container = call([*compose, "ps", "--all", "--quiet", service], "locate existing container")
    if not re.fullmatch(r"[a-f0-9]{12,64}", container):
        raise RuntimeError(f"Expected one existing container for {service}")
    if start:
        call([*compose, "start", service], "start existing container")
    while True:
        state = call(["docker", "inspect", "--type", "container", "--format",
                      "{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}",
                      container], "inspect existing container")
        if state == "running healthy" or (service == "cloudflared" and state == "running none"):
            break
        if state == "running none":
            raise RuntimeError(f"Required healthcheck is missing for {service}")
        if state != "running starting":
            raise RuntimeError(f"Recovery health failed for {service}: {state}")
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise RuntimeError(f"Timed out waiting for {service}")
        time.sleep(min(1, remaining))
except RuntimeError as error:
    sys.exit(str(error))
PY
