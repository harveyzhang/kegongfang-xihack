# 前端 Docker 开发环境

## 目标

`deploy/docker-compose.dev.yml` 的 `frontend` 服务负责长期运行 Vite 开发服务器，宿主机重启后执行一次 `docker compose up -d frontend` 即可恢复，不再依赖单独的终端会话。

前端容器监听 `5180`，Vite `/dev-api` 代理访问宿主机的后端 `8090`；MySQL、Redis 和 MinIO 的既有端口映射不变。

## 启动

在仓库根目录准备本地 `deploy/.env`（从 `deploy/.env.example` 复制并填写，不提交），然后执行：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml build frontend
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml up -d frontend
```

访问 <http://127.0.0.1:5180/>。查看日志：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml logs -f frontend
```

停止前端：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml stop frontend
```

## 验证

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml config --quiet
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml ps frontend
curl -fsS http://127.0.0.1:5180/ >/dev/null
```

`docker compose config` 只检查配置；`curl` 只证明 Vite 页面可访问。业务登录和后端 API 仍需后端进程在宿主机 `8090` 运行。
`frontend` 服务还带有基于 Node `fetch` 的 HTTP healthcheck；`docker compose ps frontend` 显示 `healthy` 才表示容器内 Vite 页面可访问。

如果 `docker compose ps frontend` 显示 `Up`，但宿主机访问 `http://127.0.0.1:5180/` 仍是 connection refused，先查看 `logs --tail=100 frontend`。日志已经显示 Vite `ready` 时，重启开发前端服务以刷新 Docker Desktop 的端口转发：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml restart frontend
curl -fsS http://127.0.0.1:5180/ >/dev/null
```

这个操作只重启 Vite 开发容器，不会重启后端、MySQL、Redis 或 MinIO。

## 已知限制

- 前端锁文件已纳入仓库，镜像构建使用 `pnpm install --frozen-lockfile`，依赖变更后需重新构建镜像并同步开发依赖卷。
- Compose 通过 `host.docker.internal` 访问宿主机后端，这是 Docker Desktop/macOS 的开发路径，不是生产反向代理方案。
- 容器使用源码 bind mount，依赖放在独立的 `frontend-node-modules` 卷，避免主机 `node_modules` 覆盖镜像依赖。
- 容器设置 `BROWSER=none`，避免 Vite 在无桌面容器内尝试调用 `xdg-open`；浏览器需由宿主机手动打开。

## 更新依赖后必须重新启动开发进程

不要在 Vite 继续运行时替换依赖卷后就宣告恢复。pnpm 的依赖路径包含 peer dependency 哈希；旧进程可能保留已被替换的解析路径。首次打开带新依赖的页面时，预构建会出现 `ENOENT`，浏览器则报 `Failed to fetch dynamically imported module`。首页或健康检查仍可能正常，因此不能仅靠首页200验收。

依赖更新按顺序执行（只操作 frontend，不停止数据库、Redis、MinIO或后端）：

```bash
(
  set -e
  docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml stop frontend
  docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml build frontend
  docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml run --rm --no-deps frontend pnpm install --frozen-lockfile --ignore-scripts
  docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml up -d --no-deps frontend
)
```

若依赖已同步而进程未更新，执行上面的 `restart frontend` 即可重新解析和预构建；不需要删除数据卷。随后重新加载浏览器，并实际打开本次改动的懒加载页面。分发功能至少核验：课程/渠道列表、选择已发布课程、读取已有分发链接、打开二维码。

本次实测该问题由重启前端恢复，未修改 CommonJS 导入写法；重启后 Vite 自动预构建了 qrcode。不要仅因依赖未写进 optimizeDeps.include 就判断代码有错。

排查开发代理错误日志时先对查询参数中的 Authorization/token 和 JWT 文本脱敏，再保存或粘贴；SSE 请求的原始URL可能含会话凭据。
