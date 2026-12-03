# 许可范围与来源

本次发行的软件及原创文档采用 [AGPL-3.0-only](../LICENSE)，适用 GNU AGPL 第 3 版，不选择“或任何后续版本”。[NOTICE](../NOTICE) 保存版权、发行标识与源代码入口。根许可为标准全文，不附加禁止商用、禁止二次开发或仅限赛事评审的限制。

## 课工坊贡献

下表定位课工坊业务与工程贡献所在的主要路径。目录或提交记录不代替著作权证明；其中的第三方既有代码及资源仍须保留其适用许可和声明。

| 路径 | 内容 | 来源快照文件数 |
|---|---|---:|
| `backend/ruoyi-modules/ruoyi-kgf-ai/**` | AI 接入、提示词、调用记录及测试 | 79 |
| `backend/ruoyi-modules/ruoyi-kgf-biz/**` | 课程、素材、试听、分发、订单、存证及测试 | 241 |
| `backend/script/sql/kgf/**` | 业务结构、迁移与示例内容 | 7 |
| `frontend/src/api/kgf/**` | API 调用与类型 | 23 |
| `frontend/src/kgf/**` | 领域工具、媒体与交互 | 36 |
| `frontend/src/views/kgf/**` | 业务页面 | 28 |
| `frontend/src/layout/kgf/**` | 布局组件 | 3 |
| `deploy/**` | 部署配方、恢复与测试脚本 | 32 |
| `scripts/**` | 发布边界工具与测试 | 2 |

还包括 `frontend/src/layout/KgfLayout.vue`、`frontend/src/assets/styles/kgf-theme.scss`、`frontend/src/assets/styles/kgf-theme.md` 中的原创贡献，以及本仓原创产品与技术文档。来源、版本及后续实现边界见 [SUBMISSION-SNAPSHOT](SUBMISSION-SNAPSHOT.md)。

## 第三方及既有授权

- RuoYi-Vue-Plus 与 plus-ui 的原有部分保留 MIT；原文和版权声明分别保存在 [backend/LICENSE](../backend/LICENSE) 与 [frontend/LICENSE](../frontend/LICENSE)，底座固定来源见 [UPSTREAM](UPSTREAM.md)。将本软件按 AGPL 发行不撤销这些部分独立享有的 MIT 权利。
- 原版本中已合法取得的其他有效许可继续适用；本次变更不单方面撤回旧授权，也不转移第三方或贡献者的版权。
- 依赖和随上游保留的资源按其自身许可处理，参见 [THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md)。这份说明不是所有直接、传递依赖和素材的完整权利审计。
- `frontend/package.json` 的 `license` 标识本前端软件的发行条件；`private: true` 仅用于防止误发布 npm 包，不表示 GitHub 仓库必须私有。`frontend/LICENSE.kegongfang` 是根目录标准 AGPL 文本的副本；`frontend/LICENSE` 保留底座 MIT。
- 在线课程数据库、外部讲师视频、供应商服务与凭据不随此源码仓分发。代码开源不自动授予外部素材、商标、肖像或声音的使用权。

## 使用及再分发

允许按 AGPL 使用、修改、分发和商用。分发时须满足适用的同许可、对应源码提供及版权和许可声明保留要求；修改程序并向用户提供网络交互时，按第 13 条提供对应源码获取方式。义务范围及例外以 [LICENSE](../LICENSE) 为准。

历史提交中的赛事评审专用声明只说明当时的发行条件。本次发行对有权授权的课工坊贡献改用 AGPL-3.0-only，不继续叠加旧评审限制。
