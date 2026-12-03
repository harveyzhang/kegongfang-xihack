#!/bin/sh
set -eu
umask 077
stage=authentication
trap 'echo "Storage initialization failed at stage: $stage; no credential values printed" >&2' 0
mc alias set kgf http://minio:9000 "$(cat /run/secrets/MINIO_ROOT_USER)" "$(cat /run/secrets/MINIO_ROOT_PASSWORD)" >/dev/null 2>&1
stage=private-buckets
for bucket in kgf-public kgf-private; do
  mc mb --ignore-existing "kgf/$bucket" >/dev/null 2>&1
  mc anonymous set none "kgf/$bucket" >/dev/null 2>&1
done
stage=application-identity
mc admin user add kgf "$(cat /run/secrets/KGF_S3_ACCESS_KEY)" "$(cat /run/secrets/KGF_S3_SECRET_KEY)" >/dev/null 2>&1
mc admin policy create kgf kgf-app /opt/kgf/policy.json >/dev/null 2>&1
mc admin policy attach kgf kgf-app --user "$(cat /run/secrets/KGF_S3_ACCESS_KEY)" >/dev/null 2>&1
trap - 0
echo 'Two private buckets and a bucket-scoped application identity are ready; configure platform OSS through the authenticated local admin page.'
