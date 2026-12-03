# 发布与协作边界

## 可发布内容

源码、锁文件、测试、SQL迁移、无秘密配置模板、构建与运维说明、许可证及必要的静态产品资源。个人媒体、数据库、日志、依赖、生成物和本机管理资料不属于Git源码。

每次发布先检查当前树：

```bash
python3 scripts/release_boundary.py
bash backend/script/security/config-boundary.sh
git diff --check
```

推送前必须在准备发布的仓库检查全部可达历史：

```bash
python3 scripts/release_boundary.py /path/to/release-repository --history
```

检查只输出文件、位置和规则，不打印命中的秘密。规则扫描不是穷尽证明；仍需审核配置来源、静态资源和授权边界。当前树通过不能清除旧提交中的秘密。

## 干净基线

若旧历史含秘密，应保留原仓库的受控恢复备份，从已审定的提交树建立独立干净发布仓库，再测试与扫描；不要把旧.git、所有分支或本地工作树拷进发布仓。不能在未经确认时重写共享历史。

只推明确选定的分支。推送后对比本地和远端commit，并确认仓库保持private。不要使用push --all或--mirror代替逐分支审核。

## 双人协作

一个私有仓库包含前后端和部署文件。长期共同维护可放入GitHub Organization，个人账号独立授权，按职责设置Write/Maintain。使用短期功能分支和PR互审；main只接收通过检查的变更。

所用GitHub计划若不支持私有仓库强制review/分支保护，文档约定不等于平台强制门禁，应明确记录限制。

## 发布与回滚

记录Git提交、镜像digest、配置版本、迁移版本、测试证据和上一版。数据库/对象存储/密钥各有独立恢复点；Git回退不等于数据恢复。服务器部署与真实AI调用需要各自的目标、凭据和授权范围。
