# 许可范围与来源边界

本快照采用分层许可。根目录 [LICENSE](../LICENSE) 是本次发行对受限原创部分的授权条件，
不是把整个代码库或第三方底座重新定义为私有产权。

## 本次受限原创范围

下表仅定位可能承载课工坊原创贡献的文件。限制只针对其中发布者有权授权的原创表达；
路径、文件数量和 Git 提交均不等于著作权归属证明，不覆盖第三方代码、依赖及其现有权利。

| 路径 | 范围说明 | 来源快照文件数 |
|---|---|---:|
| `backend/ruoyi-modules/ruoyi-kgf-ai/**` | 课工坊AI接入、提示词、调用记录及相应测试 | 79 |
| `backend/ruoyi-modules/ruoyi-kgf-biz/**` | 课工坊课程、素材、试听、分发、订单、存证及相应测试 | 241 |
| `backend/script/sql/kgf/**` | 课工坊表结构、迁移与示例内容中的原创部分 | 7 |
| `frontend/src/api/kgf/**` | 课工坊API调用与类型 | 23 |
| `frontend/src/kgf/**` | 课工坊领域工具、媒体与交互代码 | 36 |
| `frontend/src/views/kgf/**` | 课工坊业务页面 | 28 |
| `frontend/src/layout/kgf/**` | 课工坊布局组件 | 3 |
| `deploy/**` | 为课工坊编写的部署配方、恢复和测试脚本中的原创部分 | 32 |
| `scripts/**` | 为课工坊编写的发布边界工具与测试 | 2 |

另包括 `frontend/src/layout/KgfLayout.vue`、`frontend/src/assets/styles/kgf-theme.scss`、
`frontend/src/assets/styles/kgf-theme.md` 中的同类原创部分，以及本次新增的原创交付说明。
对底座其他文件所作的修改，仅其中可独立识别、有权授权的课工坊原创增量受根许可约束；
不将整个修改文件原有的第三方部分一并限制。

## 继续适用的许可

- RuoYi-Vue-Plus 与 plus-ui 的既有部分继续适用 MIT；原文及版权声明分别保留在
  [backend/LICENSE](../backend/LICENSE) 和 [frontend/LICENSE](../frontend/LICENSE)。
- 底座固定来源见 [UPSTREAM](UPSTREAM.md)，直接及传递依赖按各自的 LICENSE/NOTICE
  和包元数据处理；不以根目录许可覆盖依赖。图标、字体、数据库文件等素材单独按来源授权。
- 新增的前端 `private: true` 仅防止误发 npm 包；`license` 指向本次发行说明，
  不是撤销前端底座 MIT 或证明所有前端文件都由课工坊原创。
- 旧版本曾有效授予的宽松权利不会因新建仓库、更改元数据或本次声明自动撤回。
  若归属或旧授权不明，按原有有效许可处理或向实际权利人核实，不能仅凭本表禁止使用。
- 许可变更不赋予发布者第三方或伙伴的版权。该快照不导入后续伙伴融合提交，
  也不包含“已完成全量知识产权审计”的承诺。

本文件是适用范围说明，不是所有依赖和素材的完整许可证扫描报告。
