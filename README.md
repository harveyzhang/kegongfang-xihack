企业真实命题赛道 - 课工坊 - 星图

# 课工坊 · AI 课程生产与分发平台

课工坊面向教师、内容创作者和培训机构，把培训资料整理成可审核、可播放、可分发的多语言微课，串联课程制作、讲解、推广、存证与演示结算。

[在线体验](https://kgf.wan7426.top/) · [观看产品视频](https://kgf.wan7426.top/showcase/kgf-product-demo-20261113-complete-v2-web720p.mp4) · [部署文档](deploy/prod/README.md) · [AGPL-3.0 许可](LICENSE)

## 产品演示

点击下方封面观看 **3 分 35 秒**产品展示视频，了解资料成课、审核发布、三语讲解、存证核验与分发结算的操作流程。

[![课工坊产品演示视频：点击播放](docs/images/product-demo-cover.jpg)](https://kgf.wan7426.top/showcase/kgf-product-demo-20261113-complete-v2-web720p.mp4)

**在线新版的视频展示：**示范课程提供中文、英文、日文讲师视频，可切换课节与语言、查看对应讲稿字幕；首页也可直接播放三语讲师视频或打开完整产品演示。

在线演示持续更新。本仓源码固定于 2026-10-09，后续视频实现不包含在此快照中；[版本说明](docs/SUBMISSION-SNAPSHOT.md)列明源码范围。视频和下方在线截图展示当前产品，参赛版截图另行标注。

## 核心功能

| 功能 | 可以做什么 |
|---|---|
| 资料导入与 AI 成课 | 上传 MD、TXT、DOCX、文字型 PDF，或粘贴正文，生成微课大纲、讲稿、知识点和测验；保留知识点的资料出处。 |
| 课程审核 | 编辑生成内容，查看出处覆盖、测验自检和合规检查提示，人工核对后发布。 |
| 合成前试听 | 从课稿选取短句生成最多 8 秒试听，确认语言与音色后再进行全量合成。 |
| 三语课程讲解 | 生成中文、英文、日文讲解音频和字幕，搭配讲师形象，支持课节切换与播放进度控制。 |
| 本人素材管理 | 管理照片、录音和视频，记录本人授权、校验与课程绑定；音色复刻入口需另有可用的供应商权限及计费配置。 |
| 课程分发与实训 | 为课程建立渠道链接和二维码，记录点击与订单归因，生成并打印配套实训资料。 |
| 演示订单与结算 | 演示课程购买和机构授权，查看多方分润、授权记录，导出结算 CSV；不接入真实支付。 |
| 版权存证与核验 | 记录课程内容哈希与签名，提供公开核验入口和授权证书；存证不等于外部公链登记或司法确权。 |
| 租户与权限 | 基于 RuoYi-Vue-Plus 管理租户、账号、角色和业务访问权限。 |

资料成课流程：**导入资料 → 生成课程 → 核对内容 → 试听确认 → 三语发布 → 分发与存证 → 演示结算**。

AI 生成、翻译与语音需要配置相应服务。自动检查用于辅助审核，课程内容仍需人工确认；扫描 PDF 需先完成 OCR。

## 界面一览

**在线课程：**当前已发布示范课的讲师视频、三语切换与讲稿字幕。

![在线示范课程的讲师视频与讲稿字幕](docs/images/online-course.jpg)

**参赛版课程审核：**核对讲稿、知识点出处和评测结果，再试听并确认发布。

![参赛版课程审核与知识点出处](docs/images/course-review.png)

**参赛版分发管理：**按课程管理网点与达人渠道，生成带归因信息的分发链接。

![参赛版课程分发与渠道管理](docs/images/distribution.png)

## 技术结构

- 前端：Vue 3、TypeScript、Vite、Element Plus。
- 后端：Java 21、Spring Boot、RuoYi-Vue-Plus。
- 数据与部署：MySQL、Redis、MinIO、Docker Compose。
- 媒体处理：FFmpeg / ffprobe；AI 能力通过服务端接入外部 API。

```text
backend/   后端应用、AI 接入、课程与业务服务、数据库迁移
frontend/  工作台、课程管理与公开课程页面
deploy/    本地开发及 Linux 部署配置
docs/      技术文档、测试说明与许可范围
scripts/   发布边界检查工具
```

## 本地运行

需要 Java 21、Node.js >= 20.19、pnpm 和 Docker Compose v2。后端媒体处理需要 FFmpeg / ffprobe；Linux 后端镜像已包含这两个工具。

1. 参考 `deploy/.env.example` 创建本地 `deploy/.env`，配置数据库、Redis、对象存储及服务端密钥。
2. 参考 `frontend/.env.example` 创建 `frontend/.env.development.local`，配置客户端标识与 `/dev-api`。前端配置不得包含服务端密钥。
3. 启动依赖和开发前端：

```bash
docker compose --env-file deploy/.env -f deploy/docker-compose.dev.yml up -d
```

4. 在已加载后端运行环境变量的终端构建并启动：

```bash
cd backend
mvn -pl ruoyi-admin -am package -Pdev -DskipTests=false
java -Duser.timezone=Asia/Shanghai -jar ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev
```

开发页面默认使用 `http://127.0.0.1:5180`。全新数据库卷会执行初始化；已有数据升级时先备份，再按顺序应用缺失的迁移。

完整部署、配置和恢复步骤见 [Linux 部署文档](deploy/prod/README.md)，代码交付要求见 [发布文档](docs/RELEASE.md)。

<details>
<summary>检查与构建命令</summary>

```bash
python3 scripts/release_boundary.py --history
bash backend/script/security/config-boundary.sh
cd frontend
pnpm install --frozen-lockfile
pnpm exec vitest run
pnpm exec vue-tsc --noEmit
pnpm build:prod
```

真实 AI 调用需要另行配置凭据、授权素材和费用范围；构建通过不代表供应商调用或生产验收完成。

</details>

## 开源许可

课工坊软件及原创文档按 [GNU Affero General Public License v3.0 only（AGPL-3.0-only）](LICENSE) 发布。

允许使用、修改、分发和商用。分发受覆盖作品时须遵守相应源码提供和同许可要求；修改后通过网络向用户提供服务时，须按第 13 条向这些用户提供获取对应源码的机会。具体条件以许可全文为准。

Copyright (c) 2026 Kegongfang contributors。RuoYi-Vue-Plus、plus-ui 等上游部分保留原 MIT 许可与版权声明；本次发行不撤销已有有效授权。详见 [许可范围](docs/LICENSE-SCOPE.md)、[版权与发行说明](NOTICE)、[第三方声明](THIRD_PARTY_NOTICES.md)及 [backend/LICENSE](backend/LICENSE)、[frontend/LICENSE](frontend/LICENSE)。底座来源与固定版本见 [UPSTREAM](docs/UPSTREAM.md)。
