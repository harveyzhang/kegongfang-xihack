# Git 导出历史审计

在准备 push 脱敏导出仓前执行：

```bash
bash backend/script/security/export-history-audit.sh \
  ../kegongfang-github-export
```

脚本只输出命中的提交哈希，不打印密钥内容。返回非零表示历史仍包含私钥模式，必须先建立本地备份引用、重写导出仓历史并重新审计；脚本不会执行重写、删除、push 或外部上传。

命中历史提交时，删除/替换秘密的后续提交不等于旧历史已脱敏。在历史清理完成前不得 push。
