#!/usr/bin/env bash
set -euo pipefail

# 审计指定 Git 仓库的全部 refs，只输出提交哈希，不输出命中的密钥内容。
REPO="${1:-$(git rev-parse --show-toplevel 2>/dev/null || true)}"
if [[ -z "$REPO" || ! -d "$REPO/.git" ]]; then
  echo "usage: $0 /absolute/path/to/git-repository" >&2
  exit 2
fi

PATTERN='MIIB[[:alnum:]+/=]{20,}|BEGIN (RSA |OPENSSH )?PRIVATE KEY|VITE_APP_RSA_PRIVATE_KEY[[:space:]]*=[[:space:]]*[^$<>{[:space:]]{20,}'
matches="$(git -C "$REPO" rev-list --all | while read -r commit; do
  if git -C "$REPO" grep -q -E "$PATTERN" "$commit" -- . 2>/dev/null; then
    printf '%s\n' "$commit"
  fi
done | sort -u)"
if [[ -n "$matches" ]]; then
  echo "history audit: FAIL — matching commit hashes:" >&2
  printf '%s\n' "$matches" >&2
  exit 1
fi

echo "history audit: PASS — no matching commit history found"
