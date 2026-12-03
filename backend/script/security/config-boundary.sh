#!/usr/bin/env bash
set -euo pipefail

# 只检查当前 Git 树中的配置边界，不读取本机环境文件、不打印任何密钥值。
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
CONFIG="$ROOT/backend/ruoyi-admin/src/main/resources/application.yml"
EXAMPLE="$ROOT/frontend/.env.example"

fail() {
  echo "config boundary: FAIL — $1" >&2
  exit 1
}

grep -Fq 'enabled: ${KGF_API_DECRYPT_ENABLED:false}' "$CONFIG" \
  || fail "API encryption must default to disabled and require an environment flag"
grep -Fq 'publicKey: ${KGF_API_RSA_PUBLIC_KEY:}' "$CONFIG" \
  || fail "API RSA public key must come from the environment"
grep -Fq 'privateKey: ${KGF_API_RSA_PRIVATE_KEY:}' "$CONFIG" \
  || fail "API RSA private key must come from the environment"

if grep -Eq 'MIIBVAIB|BEGIN (RSA |OPENSSH )?PRIVATE KEY' "$CONFIG"; then
  fail "hard-coded private key material found in application.yml"
fi

grep -Fq "VITE_APP_RSA_PUBLIC_KEY = ''" "$EXAMPLE" \
  || fail "frontend example must not contain an RSA public key value"
grep -Fq "VITE_APP_RSA_PRIVATE_KEY = ''" "$EXAMPLE" \
  || fail "frontend example must not contain an RSA private key value"

if git -C "$ROOT" ls-files --error-unmatch frontend/.env.development >/dev/null 2>&1 \
  || git -C "$ROOT" ls-files --error-unmatch frontend/.env.production >/dev/null 2>&1; then
  fail "local frontend environment files must not be tracked"
fi

echo "config boundary: PASS (current tree only; history requires a separate scrub audit)"
