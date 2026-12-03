"""Read-only host preparation gate. No secret contents are printed or changed."""
import os
from pathlib import Path
import re
import sys


def fail(message):
    sys.exit(message)


env_path = Path(os.environ.get("KGF_PROD_ENV_FILE", ""))
if not env_path.is_absolute() or not env_path.is_file():
    fail("Set KGF_PROD_ENV_FILE to an existing absolute deployment env path")
config = {}
for line in env_path.read_text().splitlines():
    if not line.strip() or line.lstrip().startswith("#"):
        continue
    key, separator, value = line.partition("=")
    if not separator or not re.fullmatch(r"[A-Z][A-Z0-9_]*", key):
        fail("Use plain KEY=value deployment parameters; no shell expressions")
    if key.endswith(("PASSWORD", "SECRET", "API_KEY", "TOKEN", "PRIVATE_KEY")):
        fail(f"Secret values are forbidden in the deployment env file: {key}")
    if key in config:
        fail(f"Duplicate deployment parameter: {key}")
    config[key] = value.strip()
# Compose shell variables override --env-file; reject drift from the reviewed data timezone.
time_zone = config.get("KGF_TIME_ZONE", "UTC")
if time_zone not in {"UTC", "Asia/Shanghai"}:
    fail("KGF_TIME_ZONE must be UTC (new data) or Asia/Shanghai (matching dev data)")
if "KGF_TIME_ZONE" in os.environ and os.environ["KGF_TIME_ZONE"] != time_zone:
    fail("KGF_TIME_ZONE shell override conflicts with the deployment env file; remove the override")
hostname = config.get("KGF_MEDIA_HOST", "")
if not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?", hostname) or "." not in hostname or hostname.endswith(".invalid"):
    fail("Set the real dedicated HTTPS media hostname before deploying")
if not re.fullmatch(r"[A-Za-z0-9_-]{1,100}", config.get("KGF_PUBLIC_CLIENT_ID", "")):
    fail("Set the backend-registered public frontend client ID")
for key in ["KGF_FRONTEND_IMAGE", "KGF_BACKEND_IMAGE"]:
    value = config.get(key, "")
    if not value or "replace-with" in value or value.endswith((":latest", ":linux-local")):
        fail(f"Set an immutable release image tag or digest: {key}")
directory = Path(config.get("KGF_SECRETS_DIR", ""))
if not directory.is_absolute() or not directory.is_dir():
    fail("Prepare the absolute controlled secrets directory")
for name in ["MYSQL_ROOT_PASSWORD", "KGF_DB_PASSWORD", "KGF_REDIS_PASSWORD", "MINIO_ROOT_USER", "MINIO_ROOT_PASSWORD", "KGF_JWT_SECRET",
             "KGF_LEDGER_PRIVATE_KEY", "KGF_LEDGER_PUBLIC_KEY", "KGF_TRACK_SALT", "KGF_HEALTH_PASSWORD", "KGF_S3_ACCESS_KEY", "KGF_S3_SECRET_KEY"]:
    path = directory / name
    if not path.is_file() or path.stat().st_size == 0:
        fail(f"Missing nonempty secret file: {name}")
    if path.stat().st_mode & 0o022:
        fail(f"Secret file must not be writable by group/others: {name}")
    if name in {"KGF_REDIS_PASSWORD", "KGF_HEALTH_PASSWORD"}:
        value = path.read_text().strip()
        if not re.fullmatch(r"[A-Za-z0-9_-]{32,}", value):
            fail(f"Expected at least 32 base64url characters: {name}")
provider = Path(config.get("KGF_PROVIDER_CONFIG_DIR", ""))
if not provider.is_absolute() or not provider.is_dir():
    fail("Prepare the provider config directory (empty is allowed)")
memory_kib = int(next(line.split()[1] for line in Path('/proc/meminfo').read_text().splitlines() if line.startswith('MemTotal:')))
remaining = memory_kib // 1024 - 3392  # Includes the one-shot 64 MiB publication gate.
if remaining < 512:
    fail("Insufficient RAM: less than 512 MiB remains after the bounded runtime budget")
print(f"Preflight passed: time zone {time_zone}; {remaining} MiB remains outside service limits. Still requires image, volume, permissions and business acceptance.")
