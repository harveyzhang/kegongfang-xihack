# 课工坊前端

Vue 3 / TypeScript / Vite。开发、部署与后端边界见[项目README](../README.md)。

从本目录执行：

```bash
pnpm install --frozen-lockfile
pnpm exec vitest run
pnpm exec vue-tsc --noEmit
pnpm build:prod
```

环境示例为.env.example；实际.env文件不提交。VITE变量会进入浏览器，只能存公开配置，不能存供应商Key、数据库口令或服务端私钥。

保留实际使用的KGF布局、平台管理及权限路由。旧示例/工作流/上游布局已移除，兼容过滤只处理明确退休的组件。

来源见[UPSTREAM](../docs/UPSTREAM.md)，[MIT许可证](LICENSE)保留。

本次课工坊软件及原创文档按 [AGPL-3.0-only](../LICENSE) 发行；上面的 MIT 文件保留底座授权，范围见 [许可说明](../docs/LICENSE-SCOPE.md)。
