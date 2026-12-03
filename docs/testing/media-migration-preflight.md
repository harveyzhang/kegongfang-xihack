# 真人资产迁移前置检查

```bash
bash backend/script/acceptance/media-migration-preflight.sh
```

脚本只检查：

- `kgf_006_media_asset.sql` 是否包含真人资产所需的 5 张表；
- 当前 Docker MySQL 的 `information_schema` 是否已有这些表。

脚本不会执行 `CREATE TABLE`、不会修改数据库、不会调用供应商，连接时使用容器内既有凭据但不打印其值。输出 `migration remains pending` 时，必须先确认开发库备份/恢复点，再由负责人单独批准执行迁移。

退出码：0=表名均存在（不证明列/索引或业务验收完成）；3=环境或数据库查询失败，状态未知；4=查询成功但缺表。连接失败不会再被误报为“没有表”。
