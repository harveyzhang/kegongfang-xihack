#!/bin/sh
# Uses an operator-verified, already-local mc image; never downloads a tool during initialization.
set -eu
test "${1:-}" = --confirm-private-buckets || { echo 'Usage: bootstrap-storage.sh --confirm-private-buckets' >&2; exit 2; }
: "${KGF_MC_IMAGE:?Set a verified local minio/mc image tag or digest}"
: "${KGF_SECRETS_DIR:?Set the same absolute secrets directory as the deployment env file}"
case "$KGF_SECRETS_DIR" in /*) ;; *) exit 2 ;; esac
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
project=${KGF_PROJECT_NAME:-kegongfang-linux}
"$dir/compose.sh" config --quiet
docker image inspect "$KGF_MC_IMAGE" >/dev/null
for file in MINIO_ROOT_USER MINIO_ROOT_PASSWORD KGF_S3_ACCESS_KEY KGF_S3_SECRET_KEY; do
  test -s "$KGF_SECRETS_DIR/$file" || { echo "Missing storage credential file: $file" >&2; exit 2; }
done
docker run --rm --network "${project}_data" --memory 128m --cpus 1 --read-only --tmpfs /tmp:mode=1777 \
  --env MC_CONFIG_DIR=/tmp/mc \
  --mount "type=bind,src=$KGF_SECRETS_DIR/MINIO_ROOT_USER,dst=/run/secrets/MINIO_ROOT_USER,readonly" \
  --mount "type=bind,src=$KGF_SECRETS_DIR/MINIO_ROOT_PASSWORD,dst=/run/secrets/MINIO_ROOT_PASSWORD,readonly" \
  --mount "type=bind,src=$KGF_SECRETS_DIR/KGF_S3_ACCESS_KEY,dst=/run/secrets/KGF_S3_ACCESS_KEY,readonly" \
  --mount "type=bind,src=$KGF_SECRETS_DIR/KGF_S3_SECRET_KEY,dst=/run/secrets/KGF_S3_SECRET_KEY,readonly" \
  --mount "type=bind,src=$dir/storage-init-container.sh,dst=/opt/kgf/init.sh,readonly" \
  --mount "type=bind,src=$dir/../minio-app-policy.json,dst=/opt/kgf/policy.json,readonly" \
  --entrypoint /bin/sh "$KGF_MC_IMAGE" /opt/kgf/init.sh
