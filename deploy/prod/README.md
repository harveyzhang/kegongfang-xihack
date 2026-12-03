# 4 核 4 GiB Linux 单机部署

本目录是单实例、低并发部署配方。构建、启动、私有存储、恢复和业务验收分别留存证据；镜像成功或容器 healthy 不等于服务器业务已验收。4 GiB 是资源预算，目标架构、峰值负载和公网入口须在实际环境验证。

## 拓扑与预算

公网 HTTPS → Cloudflare Tunnel → cloudflared → Nginx → `backend:8090` → MySQL / Redis / MinIO。前端是构建后的静态文件，后端使用独立 `linux` profile；不继承上游 `prod` / `dev` 的 localhost 数据库、监控和调度配置。

- `app` 网络允许 Nginx、后端、Tunnel 访问；后端通过此网络连接已配置的 AI 服务商。
- `data` 是内部网络，供后端和 Nginx 访问数据库、Redis、MinIO；这些服务没有宿主端口。只有前端映射 `127.0.0.1:8081`，运维经 SSH 转发访问。
- 两个 HTTPS hostname 均转发至 `http://nginx:8080`：应用域名展示前端，独立媒体域名由 Host 匹配后反代签名对象。不要在 Tunnel 覆盖媒体请求的 Host。
- MinIO 控制台关闭；桶初始化使用经操作人核验的本地 `mc` 工具镜像。

| 服务                                                  |                    内存上限 |
| ----------------------------------------------------- | --------------------------: |
| 后端（Java 主进程、FFmpeg、FFprobe、PDF 子 JVM 合计） |                    1792 MiB |
| MySQL                                                 |                     640 MiB |
| MinIO                                                 |                     512 MiB |
| Redis                                                 |                     128 MiB |
| Nginx                                                 |                     128 MiB |
| Tunnel                                                |                     128 MiB |
| 常驻合计                                              |                **3328 MiB** |
| 发布检查容器（一次性，完成后退出）                    |                      64 MiB |
| 发布峰值预算                                          |                **3392 MiB** |
| 4 GiB 留给系统和余量                                  | **704 MiB**（平时 768 MiB） |

上限是待压测预算，不是性能保证。后端堆 768 MiB、Metaspace 256 MiB、直接内存 128 MiB、代码缓存 128 MiB，剩余预算供线程、原生库和子进程。管线 1 个工作线程 / 队列 4，PDF 解析并发 1；镜像包装器通过同一 `flock` 串行运行媒体工具和 PDF 子进程，争用最多等 2 秒，以退出码 75 表示可重试繁忙。`-version` 能力检查不占处理锁。每个任务自己的超时、格式检查和权限门仍保留。声音档案在确认尚未外传且本地返回 503 时保存 LOCAL_MEDIA_BUSY，可由用户显式“继续原任务”；续作携带原尝试编号，只做未完成的准备、首次上传和复刻。2038 仍复用已上传文件；2061、云端 503 和结果未知不会自动重发，供应商错误也不能伪造本地恢复标记。

MySQL buffer pool 256 MiB / 最多 30 连接，后端连接池 5；Redis 数据上限 64 MiB 且 noeviction，容量满时拒绝写入而不是悄悄踢掉登录记录；媒体临时文件在独立磁盘卷，不使用大容量 tmpfs。重任务保持低并发。若 RSS 超预算或 OOM，应减少负载、迁出对象存储或扩容，不能拿 swap 当作容量通过证据。

## 1. 构建与发布文件

### 1.1 构建机与运行服务器分开

| 环境                      | 必需工具                                                                                                      |
| ------------------------- | ------------------------------------------------------------------------------------------------------------- |
| 构建/测试机或 CI          | Java 21、Maven、Git、Node 22、pnpm 10.15.0、Python 3、`ffmpeg` / `ffprobe`、Docker Engine、Buildx、Compose v2 |
| 仅运行镜像的 Linux 服务器 | Docker Engine / Compose v2、Python 3、POSIX shell、`sha256sum`；Java、FFmpeg 和前端静态文件均在镜像中         |

Compose 必须支持 `up --wait --wait-timeout` 和 `depends_on.restart`；以 `docker compose up --help` 与配置解析核对。Ubuntu 发行版 Compose 2.40 可用。备份恢复使用普通 `start` 启动原容器，再由 `wait-service.sh` 显式等待健康，不要求 `start --wait`；等待器使用 Linux 配方已有的 Python 3，以单调时钟和子进程超时约束 Docker 调用。不要在 4GB 运行服务器上编译 Maven、前端或 MC。

Maven 媒体测试会在**构建机**调用 FFmpeg。Dockerfile 后续安装 FFmpeg 不能替代这个前置依赖。Debian/Ubuntu 构建机可由维护者安装 `ffmpeg` 包，再验证两个命令：

```sh
# 仅构建机/CI，按主机管理规范执行；不要在业务容器里临时补依赖。
sudo apt-get update
sudo apt-get install -y --no-install-recommends ffmpeg
ffmpeg -version
ffprobe -version
mvn -version
node --version
pnpm --version
python3 --version

# 仓库根；clean 清除已退休模块留下的旧 class。真实 AI smoke 默认不调用供应商。
mvn -f backend/pom.xml -pl ruoyi-admin -am clean package -Pdev -DskipTests=false
sh deploy/prod/bin/preflight.sh --static
python3 deploy/prod/test_operations.py
```

前端全量类型检查依赖 Vite 自动生成的声明。全新 checkout 与 CI 的顺序一致：install → vitest → build:prod → vue-tsc。先在构建命令的环境中提供**公开**参数，避免依赖某台机器的 .env；Client ID 应替换为后端实际登记值：

```sh
export VITE_APP_CLIENT_ID=YOUR_REGISTERED_CLIENT_ID
export VITE_APP_ENV=production
export VITE_APP_BASE_API=/prod-api
export VITE_APP_CONTEXT_PATH=/
export VITE_APP_PORT=5180
export VITE_APP_ENCRYPT=false
export VITE_APP_SSE=true
export VITE_APP_WEBSOCKET=false
(cd frontend && pnpm install --frozen-lockfile && pnpm exec vitest run && pnpm run build:prod && pnpm exec vue-tsc --noEmit)
```

Vite 构建先生成完整自动导入声明，再运行全量类型检查；不使用 build:dev 作为生产包验证。

### 1.2 本地 builder、目标架构与官方 ECR 来源

先核对目标服务器的 CPU 架构：`x86_64` 对应 `linux/amd64`，`aarch64` 对应 `linux/arm64`。本机 ARM64 验收镜像不能直接当成 AMD64 服务器产物。构建时显式选**本地** Docker context 和 builder，不能把私有 JAR 发往未经批准的 SSH/TCP/云 builder：

```sh
# 名称按构建机现场填写；不要修改全局 docker context / 代理。
export KGF_LOCAL_CONTEXT=default
export KGF_LOCAL_BUILDER=default
export KGF_BUILD_PLATFORM=linux/amd64
export KGF_SOURCE_SHA=$(git rev-parse HEAD)
export KGF_RELEASE_ID=$(git rev-parse --short=12 HEAD)
export KGF_RELEASE_DIR=/absolute/path/outside-repository/release-artifacts
mkdir -p "$KGF_RELEASE_DIR"
export KGF_PUBLIC_CLIENT_ID=YOUR_REGISTERED_CLIENT_ID

docker context inspect "$KGF_LOCAL_CONTEXT" --format '{{.Endpoints.docker.Host}}'
docker --context "$KGF_LOCAL_CONTEXT" buildx inspect "$KGF_LOCAL_BUILDER"
# 人工确认 context Host 为本机 Unix socket，且 builder 的每个 Node Endpoint 均指向该本地 context。
# 若是远程或云节点，停止构建，不仅看 builder 名称。
test -z "$(git status --porcelain)"
```

[Docker 官方说明](https://www.docker.com/press-release/docker-official-images-available-amazon-elastic-container-registry/)提供 ECR Public 的 Official Images。下面三个固定 digest 是**多架构 index**，由 `--platform` 自动选择相应的架构 manifest；不要把某次 ARM64 的单架构 digest 填进 AMD64 构建。更新版本前先用 `docker buildx imagetools inspect` 确认目标架构和 digest，记录变更，不使用浮动 `latest`。

```sh
export KGF_JAVA_BASE=public.ecr.aws/docker/library/eclipse-temurin@sha256:f04fb34e053148344e83317976114ec3f37e4b830ec8bdab5a2fe3cecd7d010b
export KGF_NGINX_BASE=public.ecr.aws/docker/library/nginx@sha256:0985e772fb9f729e6fa0980da05fca5d9c468e870eed43071545afa9d2e27d94
export KGF_NODE_BASE=public.ecr.aws/docker/library/node@sha256:c3de60bf2f9dd0ac6370e6117950ff62d6e339527e7472301c9c78a017978392

docker --context "$KGF_LOCAL_CONTEXT" buildx imagetools inspect "$KGF_JAVA_BASE"
docker --context "$KGF_LOCAL_CONTEXT" buildx imagetools inspect "$KGF_NGINX_BASE"
docker --context "$KGF_LOCAL_CONTEXT" buildx imagetools inspect "$KGF_NODE_BASE"

# 后端 context 为仓库根；.dockerignore 仅放行 jar 和审计过的启动脚本。
docker --context "$KGF_LOCAL_CONTEXT" buildx build --builder "$KGF_LOCAL_BUILDER" \
  --platform "$KGF_BUILD_PLATFORM" --load -f backend/ruoyi-admin/Dockerfile \
  --build-arg JAVA_RUNTIME_IMAGE="$KGF_JAVA_BASE" \
  --label org.opencontainers.image.revision="$KGF_SOURCE_SHA" \
  --metadata-file "$KGF_RELEASE_DIR/backend-build-metadata.json" -t "kegongfang-backend:$KGF_RELEASE_ID" .

# 前端 context 为 frontend；named context 覆盖 Node 的固定 FROM，不修改源码/全局镜像标签。
docker --context "$KGF_LOCAL_CONTEXT" buildx build --builder "$KGF_LOCAL_BUILDER" \
  --platform "$KGF_BUILD_PLATFORM" --load -f frontend/Dockerfile.prod \
  --build-context "node:22-bookworm-slim=docker-image://$KGF_NODE_BASE" \
  --build-arg NGINX_IMAGE="$KGF_NGINX_BASE" \
  --build-arg VITE_APP_CLIENT_ID="$KGF_PUBLIC_CLIENT_ID" --build-arg VITE_APP_ENCRYPT=false \
  --label org.opencontainers.image.revision="$KGF_SOURCE_SHA" \
  --metadata-file "$KGF_RELEASE_DIR/frontend-build-metadata.json" -t "kegongfang-frontend:$KGF_RELEASE_ID" frontend
```

对应基础版本是 Temurin 21 JRE Jammy、Nginx 1.30.5 Alpine、Node 22 Bookworm Slim。named context 是 [Docker 的镜像覆盖能力](https://docs.docker.com/build/concepts/context/#example-pin-or-override-images)。Client ID 是后端登记的公开标识；禁止传入 JWT/存证/供应商私钥。后端运行 UID/GID 10001，包含 FFmpeg、curl、tini、flock。

### 1.3 固定官方源码的 MC 自建工具

现成官方客户端镜像不可取得时，使用本仓库 `tools/Dockerfile.mc`，它是**从 MinIO 官方固定源码构建的工具，不冒称官方发布容器**。构建不安装宿主 Go、不运行上游安装脚本：

- 官方 tag：`RELEASE.2025-08-13T08-35-41Z`；commit：`7394ce0dd2a80935aded936b09fa12cbb3cb8096`。
- [官方源码归档](https://codeload.github.com/minio/mc/tar.gz/7394ce0dd2a80935aded936b09fa12cbb3cb8096) SHA256：`95cd293c7119f16921a6dc515a1fb74a2227f19fd994b9c8b770a154e802ac44`。
- `go.mod` SHA256：`76dbbad8795627d32a7d1a271d0b6a16a6bd4c0956262467a3b54d36ae67d622`；`go.sum` SHA256：`1592c97fca12c8ccb99f3bf1a3dc3627f4449e3b29ae78c3ff84e33e2acc8bf9`。
- Dockerfile 固定官方 ECR Go 1.23.10 / Alpine 3.22 多架构 index；构建阶段使用本机架构，通过 CGO=0 显式编译 Linux AMD64 或 ARM64。
- 源码下载 60 秒、模块下载/编译各 240 秒，核对归档与 go.mod/go.sum，执行 `go mod verify`，构建后再次核对模块文件。
- `GOSUMDB=sum.golang.org` 固定，不允许关闭校验；保留 AGPL LICENSE 与官方源码/本地构建标识。

```sh
export KGF_MC_IMAGE=kegongfang-mc:7394ce0-$(printf '%s' "$KGF_BUILD_PLATFORM" | tr / -)
docker --context "$KGF_LOCAL_CONTEXT" buildx build --builder "$KGF_LOCAL_BUILDER" \
  --platform "$KGF_BUILD_PLATFORM" --load -f deploy/prod/tools/Dockerfile.mc \
  --metadata-file "$KGF_RELEASE_DIR/mc-build-metadata.json" -t "$KGF_MC_IMAGE" deploy/prod/tools
```

若 Go 默认模块服务无法连接，只对本次工具构建加 `--build-arg GOPROXY=https://goproxy.cn` 等经维护者核验的公共模块镜像；不改宿主 `go env -w`，不设 `GOSUMDB=off`，不上传私有课工坊代码/JAR。该镜像应支持转发官方校验数据库，完整签名和固定 go.sum 校验仍由 Go 执行。复用构建前需要重新检查上游源码与工具链安全更新；固定版本用于可复核构建，不代表永远免于漏洞。

```sh
docker --context "$KGF_LOCAL_CONTEXT" run --rm --network none --read-only \
  --tmpfs /tmp:mode=1777 --memory 128m "$KGF_MC_IMAGE" --version
```

### 1.4 所有镜像的交付与加载

运行配置和初始化/备份工具都必须提前准备，不能依赖另一个开发者机器上的镜像缓存。每个镜像记录 tag、实际 digest/ID、架构、来源与版本；本地构建镜像没有远端 RepoDigest 时不能杜撰，应记录 image ID 和构建 metadata。

| 变量                                              | 用途与配置位置                                                                                                     |
| ------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| `KGF_BACKEND_IMAGE` / `KGF_FRONTEND_IMAGE`        | 本次源码构建产物，写入受控部署参数文件                                                                             |
| `KGF_MYSQL_IMAGE`                                 | MySQL 8.0.42；可从 Docker Official ECR 的同版本来源取得后固定 digest                                               |
| `KGF_REDIS_IMAGE`                                 | Redis 7.2.8；记录 Alpine/Debian 变体与实际验收版本，不把不同变体当同一镜像                                         |
| `KGF_MINIO_IMAGE`                                 | 当前配方使用 `pgsty/minio:RELEASE.2026-02-14T12-00-00Z`；单独核验发布者、许可和目标架构；不要猜测一个同名 ECR 镜像 |
| `CLOUDFLARED_IMAGE`                               | 可选公网 Tunnel；仅启用该 profile 时需要                                                                           |
| `KGF_MC_IMAGE`                                    | 上述可核验工具；供 `bootstrap-storage.sh` 读取的显式 shell 环境变量                                                |
| `KGF_BACKUP_IMAGE`                                | 已核验 Alpine helper；供备份/恢复脚本读取的显式 shell 环境变量                                                     |
| `KGF_JAVA_RUNTIME_IMAGE` / `KGF_NGINX_BASE_IMAGE` | Compose 构建基础镜像参数；手动 Buildx 构建使用 1.2 的显式 build args；仅运行成品不依赖这些基础镜像标签             |

`KGF_RELEASE_DIR` 是显式设置的仓库外交付目录；metadata、清单和镜像包均存于这里，不能指向源码根目录或前端/后端子目录。在已准备好全部**目标架构**镜像的构建机导出。下面变量必须填为实际验证的 tag/digest，不能照抄占位符。Tunnel 镜像仅在需要时追加：

```sh
export KGF_BACKEND_IMAGE=kegongfang-backend:$KGF_RELEASE_ID
export KGF_FRONTEND_IMAGE=kegongfang-frontend:$KGF_RELEASE_ID
# 明确设置与验收记录一致的 KGF_MYSQL_IMAGE、KGF_REDIS_IMAGE、KGF_MINIO_IMAGE、KGF_MC_IMAGE、KGF_BACKUP_IMAGE。
docker --context "$KGF_LOCAL_CONTEXT" image inspect "$KGF_BACKEND_IMAGE" "$KGF_FRONTEND_IMAGE" \
  "$KGF_MYSQL_IMAGE" "$KGF_REDIS_IMAGE" "$KGF_MINIO_IMAGE" "$KGF_MC_IMAGE" "$KGF_BACKUP_IMAGE" > "$KGF_RELEASE_DIR/release-images.json"
docker --context "$KGF_LOCAL_CONTEXT" image save -o "$KGF_RELEASE_DIR/kegongfang-images.tar" \
  "$KGF_BACKEND_IMAGE" "$KGF_FRONTEND_IMAGE" "$KGF_MYSQL_IMAGE" "$KGF_REDIS_IMAGE" \
  "$KGF_MINIO_IMAGE" "$KGF_MC_IMAGE" "$KGF_BACKUP_IMAGE"
(cd "$KGF_RELEASE_DIR" && sha256sum kegongfang-images.tar > kegongfang-images.tar.sha256)

# 将镜像包、SHA清单、release-images.json、构建metadata及对应配置交付目标服务器；不夹带.env或秘密文件。
# 在目标Linux机器，设KGF_RELEASE_DIR为收到的仓库外交付目录，校验通过后加载：
(cd "$KGF_RELEASE_DIR" && sha256sum -c kegongfang-images.tar.sha256)
docker image load -i "$KGF_RELEASE_DIR/kegongfang-images.tar"
docker image inspect "$KGF_BACKEND_IMAGE" "$KGF_FRONTEND_IMAGE" --format '{{.Id}} {{.Os}}/{{.Architecture}}'
```

加载后将实际镜像引用写入受控部署参数文件，镜像 ID/架构与交付清单一致才启动。离线交付仅保存镜像，不会保存数据库/对象卷；数据迁移另走第 6 节备份恢复。保留上一版镜像与配套 Compose/Nginx 配置，不使用全局清理替代回滚。

## 2. 参数、权限与秘密文件

复制 `.env.example` 到仓库外的受控部署目录，填写镜像版本、真实媒体域名、公开 Client ID 和绝对目录路径。设置 `KGF_PROD_ENV_FILE` 指向该文件；脚本不 source 参数文件，避免执行其内容。默认项目名是 `kegongfang-linux`，所有卷和网络由 Compose 项目前缀隔离。

```sh
export KGF_PROD_ENV_FILE=/srv/kegongfang/config/linux.env
# 主项目保持默认值；只在恢复演练时指定新名字。
export KGF_PROJECT_NAME=kegongfang-linux
sh deploy/prod/bin/preflight.sh --host
```

`KGF_SECRETS_DIR` 下逐文件存放以下值，文件名即配置键：

- `MYSQL_ROOT_PASSWORD`、`KGF_DB_PASSWORD`、`KGF_REDIS_PASSWORD`。
- `MINIO_ROOT_USER`、`MINIO_ROOT_PASSWORD`；两者只交给 MinIO 和显式初始化工具。
- `KGF_S3_ACCESS_KEY`、`KGF_S3_SECRET_KEY`：独立应用账号，限定两个课程桶，平台不能使用 MinIO root 账号。
- `KGF_JWT_SECRET`、`KGF_LEDGER_PRIVATE_KEY`、`KGF_LEDGER_PUBLIC_KEY`、`KGF_TRACK_SALT`、`KGF_HEALTH_PASSWORD`。

密码/随机值由操作人通过现有凭据流程准备；Redis 和健康密码使用至少 32 位 base64url 字符，其他密码也应独立且强随机。存证密钥必须为匹配的 Ed25519 Base64 DER；迁移已有课程时必须保留原存证密钥，不能临时重建。

Compose 文件型 secret 可能保留宿主文件 UID/权限。为容器 UID 10001、redis 用户等提供**专用可读副本**，不能直接放宽原始凭据文件：例如外层目录 root:root 0700，专供挂载的 secret 文件 0444；目录不可被其他宿主用户遍历，但单文件挂载到指定容器后可读。不要把 secrets 目录整体挂给前端。先用将发布的镜像做文件可读性验证再启动业务。

`KGF_PROVIDER_CONFIG_DIR` 是只读 Spring configtree 目录，可先建为空目录。启用 AI 时由操作人放入需要的 `MINIMAX_API_KEY` 等文件，禁止写入浏览器构建参数；只有后端可见。供应商的实名状态、权限、费用、素材授权仍需单独验收。默认真人资产、复刻、问答、宣传功能均关闭。只读挂载目录本身及文件也需要容器可读权限。

### 2.1 时区随已有数据固定

部署参数只有一个时间开关，MySQL 容器 `TZ`、后端 `TZ`、JVM `-Duser.timezone` 和 JDBC `serverTimezone` 共用 `KGF_TIME_ZONE`。MySQL 显式使用 `--default-time-zone=SYSTEM`，由容器的时区决定偏移；不依赖恢复 MySQL 的系统时区表。

| 数据来源 | 部署参数 | MySQL 当前预期偏移 |
| --- | --- | --- |
| 全新空库 | `KGF_TIME_ZONE=UTC`（省略时也为 UTC） | 0 秒 |
| 当前 dev 的已有课程 | `KGF_TIME_ZONE=Asia/Shanghai` | +28800 秒 |

dev 的 JDBC 使用 `GMT+8`、MySQL 使用 `+08:00`、宿主 JVM 应使用 `Asia/Shanghai`；迁移前必须现场核对。`kgf_ledger_entry.created_at` 是无时区的 `DATETIME(3)`，账本哈希使用 JDBC 读取后的 epoch 毫秒。将原东八区数据直接按 UTC 读取会改变 epoch，导致原哈希和签名校验失败。必须保留原时间语义、原始毫秒和签名，不能改账本字段、课程哈希、`license_json` 原文或重新签名来“修复”。

时区写入受控参数文件并随快照记录，已有数据不能随意切换。预检仅接受上述两个值，拒绝重复参数及 shell 中与文件冲突的 `KGF_TIME_ZONE`；避免 shell 覆盖 Compose 的 `--env-file`。不要用额外 Compose override 或 provider configtree 覆盖 JDBC/JVM/数据库时间设置。恢复旧的 Linux UTC 快照时继续使用 UTC；只有已核对的 dev 数据选择东八区。

启动目标数据服务后，以只读查询核验实际 MySQL 时间：

```sql
SELECT @@global.time_zone, @@session.time_zone, @@system_time_zone,
       TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), NOW()) AS offset_seconds;
```

目标 global/session 应为 `SYSTEM`，偏移应符合表格。还须核验实际 JVM `user.timezone`、已加载的 JDBC 配置、原始 `DATETIME(3)` 文本与通过应用读回的 epoch 毫秒，并用原公钥验证整条存证链；仅看容器 `TZ` 或静态配置不足以通过迁移验收。目标镜像必须包含本节对应的新 profile，不能只改 Compose 后运行旧 JAR。

## 3. 首次空库与私有桶初始化

先只启动本项目的数据服务，不启动公网入口：

```sh
sh deploy/prod/bin/compose.sh up -d --no-build mysql redis minio
sh deploy/prod/bin/bootstrap-db.sh --confirm-empty-database
```

初始化脚本先确认 `kegongfang` 数据库零张表，随后加载 `ry_vue_5.X.sql` 和 `kgf_001`–`kgf_007`；不依赖已退休的工作流/定时任务 SQL。会清除上游示例 OSS 配置并停用 test/test1 示例账号。中断后数据库不是空库时拒绝重跑；先核对已执行步骤，禁止为了重跑直接删除数据库或卷。已有数据库走单独的备份/迁移审查，不能执行此脚本。

桶和应用账号初始化使用操作人已核验并提前加载的 MC 镜像，可选择可取得的官方发布镜像或第 1.3 节固定源码自建工具。脚本不会自动安装或拉取工具；`KGF_MC_IMAGE` 必须显式 export，不是只写进部署参数文件：

```sh
export KGF_MC_IMAGE=YOUR_VERIFIED_LOCAL_MC_IMAGE
export KGF_SECRETS_DIR=/srv/kegongfang/config/secrets
sh deploy/prod/bin/bootstrap-storage.sh --confirm-private-buckets
```

脚本仅连接本项目内部的 `minio:9000`，创建 `kgf-public` / `kgf-private` 两个**私有**桶（名称 public 不代表匿名权限），清除匿名访问，并建立桶级应用账号及 `minio-app-policy.json` 权限。操作人须额外验证匿名 GET/List 被拒绝；静态声明不能代替远端桶权限。

## 4. 回环启动、改初始密码、填写 OSS

```sh
sh deploy/prod/bin/compose.sh up -d --no-build backend nginx
```

后端必须通过：数据库/Redis/MinIO 健康依赖、秘密文件读取、Java 21、媒体工具和经 Basic 认证的 `/actuator/health`。健康账号只用于容器内部检查；Nginx 禁止转发 Actuator/Swagger。`/healthz` 只证明静态前端，不能代替业务验收。

由 SSH 将服务器 `127.0.0.1:8081` 转发至操作人本机，在回环页面登录后**修改初始管理员密码**，确认示例账号已停用。随后在管理页填写 OSS：

| 配置键        | 桶            | 是否默认 | endpoint     | domain                 | is_https | 策略    |
| ------------- | ------------- | -------- | ------------ | ---------------------- | -------- | ------- |
| `kgf-course`  | `kgf-public`  | 是       | `minio:9000` | `https://实际媒体域名` | N        | PRIVATE |
| `kgf-private` | `kgf-private` | 否       | `minio:9000` | `https://实际媒体域名` | N        | PRIVATE |

两条配置使用前一步创建的应用账号，只有 `kgf-course` 是默认。内部 endpoint 是 Docker HTTP；MinIO 客户端支持独立的显式 HTTPS domain 用于签名，浏览器不能接收到 `minio:9000` 内部地址。`KGF_MEDIA_ASSETS_OSS_CONFIG_KEY=kgf-private` 已在 Compose 中配置。

通过 UI 保存配置会刷新平台缓存；不要直接填数据库后假设 Redis 缓存已同步。域名必须与签名 Host 完全一致，Tunnel 不得覆盖 Host。媒体代理仅允许 GET/HEAD、对象路径和带签名的请求，不允许桶列表/写入/管理操作，也不记录签名 query。

## 5. 开公网前的强制检查

确认两个 hostname 的 HTTPS、DNS/Tunnel 访问策略后，将 token 放入仓库外专用文件；Compose 只读 secret 挂载，不放进命令参数。执行：

```sh
export KGF_ACCEPTANCE_ORIGIN=http://127.0.0.1:8081
sh deploy/prod/bin/smoke.sh
sh deploy/prod/bin/publish.sh --confirm-public
```

`publish-gate` 必须成功退出后 cloudflared 才能启动：核验没有启用的初始密码/示例账号、初始管理员密码已替换、前端 Client ID 已登记、两条私有 OSS 配置齐全。每次 `publish.sh` 强制创建新的 gate 容器，避免复用旧通过记录。此检查识别公开种子哈希和示例账号，不等于密码强度审计或实际桶权限验收；不能绕过脚本/检查容器直接开放宿主端口。

还须在目标机器完成：登录与租户隔离；课程创建/发布/三语播放/字幕/存证；已授权素材上传及预览，Range `206`、URL 到期和撤回访问边界；已启用功能的试听与复刻、SSE 增量/停止/超时。真实外部调用只在账户权限和费用范围已批准后进行。

## 6. 备份、隔离恢复、回滚

备份工具镜像需事先拉取并核验，运行时不给它网络。维护停止会等待有界退出：后端最多 5 分钟，Nginx 容器最多 20 秒，worker/SSE 连接最多 10 秒后结束；等待期间应观察关闭日志，不提前强制杀死进程。下面操作会停止本项目写入，备份数据含敏感内容：

```sh
export KGF_BACKUP_IMAGE=alpine:3.22
sh deploy/prod/bin/backup.sh --confirm-stop-writes /srv/kegongfang/backups/UNIQUE_SNAPSHOT
```

脚本停止 Tunnel/Nginx/后端后导出 MySQL，保存 Redis，再停 Redis/MinIO 截取它们的卷；写 SHA256 清单和 COMPLETE 标记。失败保留不完整备份但不写 COMPLETE；退出时只恢复原本运行的服务，并按数据服务健康 → 后端健康 → Nginx健康 → 原有Tunnel逐级恢复。

每阶段仅执行 `start`，不使用 `up`，因此不会重建容器或采纳已漂移的配置；容器定位、启动和健康等待共用每服务 120 秒期限，容器查询同样受剩余时限约束；等待期间固定检查启动前已有的容器 ID。MySQL/Redis/MinIO/后端/Nginx 必须同时 running 与 healthy，缺少健康检查也拒绝恢复；Tunnel 无健康检查时仅要求 running，若配置了健康检查则同样要求 healthy。

任一健康门失败/超时停止后续恢复；数据层未健康时后端及公网入口保持停止，需要人工核对。保留原备份失败退出码；快照成功但运行服务未恢复时也返回非零。不会启动之前未运行的 Tunnel，不删除卷。把备份加密复制到异机，存证密钥/秘密文件通过原凭据系统单独备份，不能推入 Git。

脚本的离线回归运行 `python3 -m unittest discover -s deploy/prod -p 'test_*.py'`。需要验证目标 Compose CLI 时，先准备已核验的本地 Alpine 兼容镜像，再显式执行：

```sh
KGF_FIXTURE_IMAGE=alpine:3.22 python3 deploy/prod/test_operations.py --real-compose-fixture
```

该测试不拉镜像；创建唯一命名的 6 个 32 MiB 容器，均无端口、无网络、无业务卷。它实际验证备份失败后的恢复、原容器 ID/配置保持，以及数据不健康时业务和入口继续停止；结束只清理自己的项目。该测试不是课程数据备份或业务恢复演练。

至少做一次全新项目的恢复演练：

```sh
export KGF_PROJECT_NAME=kegongfang-linux-restore-unique-id
# unique-id 仅小写字母/数字/连字符；使用独立受控参数文件，AI 功能保持关闭。
sh deploy/prod/bin/restore.sh --confirm-new-target /srv/kegongfang/backups/UNIQUE_SNAPSHOT
```

恢复要求新项目的 MySQL/Redis/MinIO 卷均不存在；验证校验和后创建并导入，不覆盖任何现有卷。恢复必须使用与快照匹配的数据库、对象存储及存证密钥配置。恢复只启动数据服务，后端、公开入口和供应商任务保持停止。核对课程/订单/对象摘要/授权和存证密钥后再考虑受控回环验收；恢复项目不得直接启动同端口 Nginx，必须先独立指定不同回环端口。

应用回滚：保存当前镜像与配套配置，关闭 Tunnel，改回上一版镜像/配置，再仅重建 backend/nginx、做健康和业务检查，最后重新跑公开 gate。数据库有不兼容迁移时，镜像回滚不能代替数据恢复；停止写入后由负责人按已验证快照恢复。严禁全局 `docker system prune`、本项目 `down -v` 或重启其他项目。

### 6.1 dev 已有课程迁移到 Linux

本节是已有数据迁移顺序。第 3 节的 `bootstrap-db.sh` 仅供空业务库创建初始结构，不能在 dev dump 导入前后执行。上述 `backup.sh` / `restore.sh` 是 **Linux 配方快照**的成对工具；不能让它们直接备份 dev，也不能把 dev 导出文件伪装为带 `COMPLETE` 的 Linux 快照。

1. **盘点与恢复点**：记录源版本、表结构/表数/关键记录数、时区、原存证公钥指纹、课程与授权原文摘要、桶和对象 key/大小/摘要清单。源 dev 使用宿主 8090 后端、Docker 数据服务和不同凭据入口；按已核验的 dev 配置单独准备逻辑 MySQL dump、对象备份及校验和，保存源运行命令与恢复方法。不要直接复制 MySQL 数据卷：dev 的 `lower_case_table_names=1` 与 Linux 默认值不同，物理目录不能当作跨配置逻辑迁移。
2. **真正停止源写入**：先关闭用户入口，等待生成、上传、发布、订单和后台任务结束，再停止已核验的宿主 8090 Java 进程。仅停 dev Compose 的前端或不存在的 `backend` 服务不会停掉宿主 Java。确认进程/监听及活动任务均停止后，才导出 MySQL 和对象；导出期间不能重新开放源写入。只操作本项目的精确进程和容器，不使用广泛 `pkill`、全局 Compose 停服或卷删除。
3. **保留身份与签名语义**：通过受控秘密流程迁移原 Ed25519 私钥/公钥、`KGF_TRACK_SALT` 和原 JWT 配置；不打印它们，不因目标启动缺值而新生成。目标数据库/Redis/MinIO 服务账号可独立配置，但应用访问权限须匹配。目标参数先设 `KGF_TIME_ZONE=Asia/Shanghai`，复核源确为这一语义；发现源配置不一致时先停在审查门。
4. **独立空目标导入**：使用新项目、新卷，仅启动数据服务。确认目标业务库零张表，校验 dump 后直接导入现有结构与记录，不加载种子 SQL。逐一核对表名大小写、schema 迁移版本和记录数。后端、公开入口和真实供应商功能保持关闭，不能覆盖已有目标库或原 dev 数据。
5. **桶与配置映射**：以源 `sys_oss_config` 和实际对象清单为准，记录源桶 → 目标 `kgf-public` / `kgf-private` 的映射，并保持每个被引用对象的 key、字节和相应元数据。桶名 public 仍必须私有。确认历史 `sys_oss` / 课程 / 形象 / 声音引用均可对应，不能仅修改桶名后假定历史对象已迁移；MinIO root 不作为平台应用账号。目标仅更新经审查的运行 OSS endpoint、HTTPS domain、应用账号和桶映射，通过管理入口刷新缓存；存证覆盖的课程及授权原文保持不变。
6. **Redis 单独处理**：dev Redisson `keyPrefix` 为空，Linux 为 `kgf:linux:`。不能把 dev Redis 快照直接导入后假定会话、限流、缓存和任务状态可继续使用，也不要批量改 key 前缀。默认使用新目标 Redis，让用户重新登录、重建可派生缓存；在停写前确认没有必须保留的未完成任务或业务状态。原 Redis 只保留为源恢复备份。Linux 同配置灾难恢复仍使用成对快照中的 Redis。
7. **读回后切换**：先保持源停写，在目标做受控回环验收；核对整链 hash/签名、课程哈希、`license_json` 原文摘要、数据计数与对象清单完全一致，再验证历史课程播放/字幕/授权、签名 URL 与 Range。记录精确毫秒和时区证据，最后运行公网发布门。若失败，保留目标证据并保持入口关闭，由负责人选择恢复原源服务或修复目标；不能同时开放两端写入。

本仓部署回归只验证配置和预检边界；实际 dump/import、JDBC epoch、原 `LedgerChain`、对象及业务读回证据必须由本次迁移现场产生。备份和秘密归部署方受控运行区，不能进入 Git。

## 验收门与交付记录

每次发布分别记录以下结果，不把低一级通过当作高一级完成：

1. **源码与构建**：确认源码 SHA/干净树、锁文件、FFmpeg 等测试依赖；单测/类型检查、目标架构镜像构建、实际运行用户/工具版本和来源校验通过。基于旧镜像或只跑 `nginx -t` 不能证明新镜像构建通过。
2. **隔离整栈**：用新项目、新卷和合成测试数据启动；MySQL/Redis/MinIO/后端/前端全部健康，登录、API、SPA深链、管理边界与公开 gate 正负例通过。不要使用开发数据库/真实用户素材做初始化演练。
3. **存储与恢复**：真实私有桶匿名拒绝；已授权对象签名/Range/到期验证；备份、校验和与全新隔离恢复完成，核对数据和对象摘要。脚本 mock 负测不能替代实际恢复。
4. **目标服务器**：确认镜像架构兼容；记录 4 GiB 目标机的 RSS/CPU/磁盘、完整工作流峰值和重启结果，无 OOM/数据丢失且仍有系统余量。本机大内存环境设容器上限不等于 4 GiB 服务器压力验收。
5. **对外业务**：HTTPS/域名/Tunnel策略及真实供应商账户、权限、费用和素材授权分别确认。功能开关、工具存在和来源校验不等于真实 AI 输出质量验收。

交付记录保存在部署方项目管理目录，至少包含源 SHA、平台、所有镜像引用/ID与来源、构建metadata、测试与业务证据索引、备份恢复点和未通过项。任何未通过项明确保留为待验收，不用静态文档或旧现场记录代替。
