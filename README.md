企业真实命题赛道 - 课工坊 - 星图

> 独立参赛源码快照：2026-10-09，来源 `d212263`，未包含后续伙伴数字人模块与合并历史。
> 本次2026-12-02发行采用 [赛事评审专用许可](LICENSE)，仅适用于有权授权的自研部分；
> 第三方MIT及已有有效授权保持，详见 [许可范围](docs/LICENSE-SCOPE.md) 和 [来源与版本边界](docs/SUBMISSION-SNAPSHOT.md)。

# 课工坊

从资料生成、审核和发布多语言课程，支持音色试听、私人素材授权、分发、演示订单结算与存证。AI 能力使用外部 API；本仓不包含模型权重、运行数据库、个人媒体或凭据。

## 目录与运行要求

| 目录 | 内容 |
|---|---|
| backend/ruoyi-admin | Spring Boot 入口，Java 21 |
| backend/ruoyi-modules/ruoyi-kgf-ai | AI 客户端和调用记录 |
| backend/ruoyi-modules/ruoyi-kgf-biz | 课程、媒体、分发、订单、存证 |
| backend/ruoyi-modules/ruoyi-system | 用户、权限、租户及必要管理功能 |
| backend/ruoyi-common | 仍被实际功能依赖的公共组件 |
| frontend | Vue 3 / Vite 前端，Node >=20.19、pnpm |
| deploy | 开发环境与完整 Linux 部署配置 |
| backend/script/sql | MySQL 基础结构与课工坊迁移 |
| docs | 随代码演进的技术文档 |
| scripts | 发布边界检查工具 |

示例、生成器、工作流、独立监控及调度服务已从本产品源码和依赖中移除。旧数据库菜单由前端精确过滤已退休组件；清理源码不会删除已有业务数据。

## 本地开发

1. 配置 Java 21、Node 和 pnpm，以及 Docker Compose v2。后端媒体测试和处理还需要 PATH 中的 FFmpeg / ffprobe；Linux后端镜像已包含这两个工具。
2. 从 `deploy/.env.example` 创建本地 `deploy/.env`，填写数据库、Redis、对象存储、JWT 和存证密钥。文件受忽略规则保护；团队推荐在仓库外保管秘密，通过本地符号链接或环境注入。
3. 从 `frontend/.env.example` 创建 `frontend/.env.development.local`，设置公开客户端标识和 `/dev-api`。前端配置不得包含服务端秘密。
4. 启动依赖与开发前端：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml up -d
```

全新 MySQL 卷初始化基础结构与课工坊迁移。已有卷不会自动重跑初始化；升级时先备份、核对已执行迁移，再有序应用缺失部分。

5. 在已加载运行环境变量的终端构建并启动后端：

```bash
cd backend
mvn -pl ruoyi-admin -am package -Pdev -DskipTests=false
java -Duser.timezone=Asia/Shanghai -jar ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev
```

开发页默认 `http://127.0.0.1:5180`，后端仅回环监听8090。Docker Desktop开发代理与Linux生产容器网络不同，Linux部署使用专属配置。空对象存储配置需由管理员配置账户和私有桶；不要恢复上游示例口令。

## 检查与构建

```bash
python3 scripts/release_boundary.py
bash backend/script/security/config-boundary.sh
cd frontend
pnpm install --frozen-lockfile
pnpm exec vitest run
pnpm exec vue-tsc --noEmit
pnpm build:prod
```

调用真实AI的测试默认不运行；必须显式配置供应商凭据、费用范围和授权素材。单元测试、构建成功不等于供应商或生产验收成功。

## Linux部署与协作

[Linux部署与恢复](deploy/prod/README.md)描述Java21/FFmpeg、完整Compose、4GB资源预算、初始化和公开入口门禁。4GB是低并发验收目标，不是未压测的并发承诺。前后端在本机或CI构建，服务器使用固定版本镜像。

[发布与协作边界](docs/RELEASE.md)说明干净基线、分支和推送检查。功能分支经审查后合并，前后端接口和迁移放在同一变更中。禁止把运行文件、秘密或未经审计的全部分支一并推送。

## 能力边界

声音复刻需有效个人授权及供应商账户/计费条件。普通语音和复刻可单独配置语音Key，范围包括全部语音调用；不要把订阅额度和按量余额混为一谈。真人口型视频与美化需要额外可用引擎，不能用静态头像宣传为已完成的真人视频。

## 来源与许可证

底座来源及固定版本见 [UPSTREAM](docs/UPSTREAM.md)，原许可证分别保留在 [backend/LICENSE](backend/LICENSE) 和 [frontend/LICENSE](frontend/LICENSE)。不要删除原作者版权与许可证。
