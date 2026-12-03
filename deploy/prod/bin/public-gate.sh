#!/bin/sh
# Runs inside a one-shot container before cloudflared can start.
set -eu
case "${KGF_PUBLIC_CLIENT_ID:-}" in ''|*[!A-Za-z0-9_-]*) exit 2 ;; esac
case "${KGF_MEDIA_HOST:-}" in ''|*[!A-Za-z0-9.-]*|*.invalid) exit 2 ;; esac
export MYSQL_PWD=$(cat /run/secrets/KGF_DB_PASSWORD)
query() { mysql --batch --skip-column-names -hmysql -ukgf -Dkegongfang -e "$1"; }
# The value is the public upstream seed hash, never an operator credential.
seed='$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2'
sample_seed='$2a$10$b8yUzN0C71sbz.PhNOCgJe.Tu1yWC3RNrTyjSQ8p1W0.aaUXUJ.Ne'
seeded=$(query "SELECT COUNT(*) FROM sys_user WHERE status='0' AND del_flag='0' AND (password IN ('$seed','$sample_seed') OR user_name IN ('test','test1'));")
test "$seeded" = 0 || { echo 'Public gate failed: an active initial/example account still exists' >&2; exit 2; }
changed=$(query "SELECT COUNT(*) FROM sys_user WHERE user_id=1 AND del_flag='0' AND status='0' AND password <> '$seed' AND password REGEXP '^[$]2[aby][$]' AND LENGTH(password)=60;")
test "$changed" = 1 || { echo 'Public gate failed: initial administrator credential has not been replaced' >&2; exit 2; }
client=$(query "SELECT COUNT(*) FROM sys_client WHERE client_id='$KGF_PUBLIC_CLIENT_ID' AND status='0';")
test "$client" = 1 || { echo 'Public gate failed: frontend client is not registered/enabled' >&2; exit 2; }
storage=$(query "SELECT COUNT(*) FROM sys_oss_config WHERE tenant_id='000000' AND ((config_key='kgf-course' AND bucket_name='kgf-public') OR (config_key='kgf-private' AND bucket_name='kgf-private')) AND access_policy='0' AND endpoint='minio:9000' AND is_https='N' AND domain='https://$KGF_MEDIA_HOST' AND LENGTH(access_key)>0 AND LENGTH(secret_key)>=16;")
default_storage=$(query "SELECT COUNT(*) FROM sys_oss_config WHERE tenant_id='000000' AND config_key='kgf-course' AND status='0' AND access_policy='0';")
defaults=$(query "SELECT COUNT(*) FROM sys_oss_config WHERE status='0';")
test "$storage" = 2 && test "$default_storage" = 1 && test "$defaults" = 1 || { echo 'Public gate failed: explicit private OSS settings are incomplete' >&2; exit 2; }
echo 'Publication configuration gate passed; actual bucket policy and business acceptance are separate required checks.'
