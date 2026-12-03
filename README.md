企业真实命题赛道 - 课工坊 - 星图

# 课工坊 · AI 课程生产与分发平台

课工坊是一套面向教师、内容创作者、培训机构和企业的多租户 SaaS 课程平台，把知识与培训资料整理成可审核、可播放、可授权分发的多语言微课，串联 AI 讲师、课程制作、推广、实训与存证。可用于企业内部知识培训、新员工入职、门店操作教学和课程内容运营。面向多种国际语言的课程生产与传播，目前在线以中文、英文、日文示例展示完整流程。

[在线体验](https://kgf.wan7426.top/) · [▶ 直接播放完整视频](https://kgf.wan7426.top/showcase/kgf-product-demo-20261113-complete-v2-web720p.mp4) · [部署文档](deploy/prod/README.md) · [AGPL-3.0 许可](LICENSE)

## 产品演示

### [▶ 直接播放完整版产品视频 · 3 分 35 秒](https://kgf.wan7426.top/showcase/kgf-product-demo-20261113-complete-v2-web720p.mp4)

视频由课工坊官网提供，点击标题或封面即可打开；也可在[官网首页](https://kgf.wan7426.top/)点击“观看完整产品演示”。GitHub 页面保留封面与跳转入口。

[![课工坊产品演示视频：点击播放](docs/images/product-demo-cover.jpg)](https://kgf.wan7426.top/showcase/kgf-product-demo-20261113-complete-v2-web720p.mp4)

**AI 数字人视频展示：**[示范课程](https://kgf.wan7426.top/p/course/2108365830500126721)提供中文、英文、日文讲师视频，可切换课节与语言、查看对应讲稿字幕。官网的讲师口播视频属于扩展展示，功能范围与使用条件见[功能全览](docs/FEATURES.md)。

## 课工坊功能全览

| 功能 | 可以做什么 |
|---|---|
| SaaS 与多租户 | 按租户管理账号、角色、菜单套餐、有效期和用户数量，组织课程、素材、渠道及业务记录；支持独立部署。 |
| 资料上传与解析 | 上传 MD、TXT、DOCX、文字型 PDF，或粘贴正文；先预览解析结果，再由 AI 生成课程。 |
| AI 成课与内容审核 | 生成三节微课的大纲、讲稿、知识点和测验，保留出处；可编辑并查看评测与合规提示。 |
| AI 数字人形象 | 生成四种职业讲师形象预设，选择讲师照片与音色并绑定课程。 |
| 合成前音色试听 | 通常试听 5–8 秒、上限 8 秒；短句按实际时长播放，确认语言与声音后再正式合成。 |
| 多语言讲解与字幕 | 面向多种国际语言的课程讲解，当前展示中文、英文、日文示例，支持课节切换、字幕、进度控制与语音自检；其他语种的接入条件见[语言范围](docs/FEATURES.md#多语言能力与当前展示)。 |
| 本人形象与声音复刻 | 采集或上传照片、录音和视频，管理授权、校验与课程绑定；个人音色复刻需供应商 API 权限与计费配置。 |
| 背景音乐与课程问答 | 配乐支持预览、同步暂停和关闭；课程问答支持按内容回答，语音输入输出需配置服务，问答默认关闭。 |
| 授权分发与渠道归因 | 管理达人、网点和渠道，生成课程链接与二维码，统计点击、订单归因及实训包领取。 |
| 实训包与企业培训 | 生成教案、练习、教师指南并打印，适用于员工知识培训、门店教学和网点实训。 |
| 演示订单与分润 | 演示课程购买、机构授权、商用授权及多方分润，查看证书与结算 CSV；未接真实支付与转账。 |
| 版权存证与核验 | 记录内容哈希、存证链与签名，提供公开核验入口；不代表外部公链登记或司法确权。 |
| 宣传短片 | 提供任务创建、状态查询与预览入口；需单独开启并配置视频服务。 |
| 运营工作台 | 汇总课程、语种、点击、演示订单、实训包及 AI 调用、耗时和估算费用。 |

资料成课流程：**上传与解析 → AI 成课 → 内容审核 → 音色试听确认 → 多语言翻译与合成 → 发布与存证 → 授权分发与实训**。

查看[完整功能与配置条件](docs/FEATURES.md)，或按[图文操作指南](docs/USER-GUIDE.md)了解上传、试听、多语言生成示例、数字人与分发的具体步骤。企业内部使用应另行配置课程访问范围；后台多租户隔离不等于公开课程链接只能由员工访问。

本仓当前内置中英日课程流程；其他国际语言需补齐翻译、音色、字幕及页面配置并完成验收。AI 生成、翻译、语音和视频需要相应服务。照片形象、个人声音复刻与口播视频分别有自己的处理流程，不能将素材上传成功当作视频生成完成。扫描 PDF 需先 OCR，生成结果仍需人工审核。

## 界面一览

**在线课程：**当前已发布示范课的讲师视频、三语切换与讲稿字幕。

![在线示范课程的讲师视频与讲稿字幕](docs/images/online-course.jpg)

**课程审核界面：**核对讲稿、知识点出处和评测结果，再试听并确认发布。

![课程审核与知识点出处](docs/images/course-review.png)

**分发管理界面：**按课程管理网点与达人渠道，生成带归因信息的分发链接。

![课程分发与渠道管理](docs/images/distribution.png)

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

Copyright (c) 2026 Kegongfang contributors。RuoYi-Vue-Plus、plus-ui 等上游部分保留原 MIT 许可与版权声明；本次发行不撤销已有有效授权。详见 [许可范围](docs/LICENSE-SCOPE.md)、[版权与发行说明](NOTICE)、[第三方声明](THIRD_PARTY_NOTICES.md)及 [backend/LICENSE](backend/LICENSE)、[frontend/LICENSE](frontend/LICENSE)。底座来源见 [UPSTREAM](docs/UPSTREAM.md)。
