# 安全配置边界检查

从仓库根目录执行：

```bash
bash backend/script/security/config-boundary.sh
```

检查器只读取当前 Git 树中的 `application.yml`、`frontend/.env.example` 和跟踪文件清单，不读取 `deploy/.env` 或 `50_Local` 凭据，也不会打印密钥。

通过条件：

- API 加解密默认关闭，只有 `KGF_API_DECRYPT_ENABLED=true` 才启用；
- RSA 公钥和私钥只从 `KGF_API_RSA_PUBLIC_KEY` / `KGF_API_RSA_PRIVATE_KEY` 注入；
- 当前配置和前端示例没有硬编码 RSA 私钥；
- 本机前端环境文件没有被 Git 跟踪。

这个检查只证明当前树，不证明 Git 历史已经脱敏。导出仓历史必须先单独审计和重写，再允许外部 push。
