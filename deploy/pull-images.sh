#!/usr/bin/env bash
# 经国内公共镜像源拉取开发/部署所需镜像，并改回官方标签；compose 文件保持官方镜像名。
# 用法：deploy/pull-images.sh [镜像源]，默认 docker.m.daocloud.io，失败时自动改用 docker.1ms.run
set -euo pipefail
PRIMARY="${1:-docker.m.daocloud.io}"
FALLBACK="docker.1ms.run"
IMAGES=(
  "library/mysql:8.0.42|mysql:8.0.42"
  "library/redis:7.2.8|redis:7.2.8"
  "pgsty/minio:RELEASE.2026-02-14T12-00-00Z|pgsty/minio:RELEASE.2026-02-14T12-00-00Z"
)
for entry in "${IMAGES[@]}"; do
  src="${entry%%|*}"; dst="${entry##*|}"
  if docker image inspect "$dst" >/dev/null 2>&1; then
    echo "已存在：$dst"; continue
  fi
  if docker pull "$PRIMARY/$src"; then
    docker tag "$PRIMARY/$src" "$dst"
  else
    docker pull "$FALLBACK/$src"
    docker tag "$FALLBACK/$src" "$dst"
  fi
  echo "已就绪：$dst"
done
docker image inspect --format '{{index .RepoTags 0}} {{.Id}}' mysql:8.0.42 redis:7.2.8 pgsty/minio:RELEASE.2026-02-14T12-00-00Z
