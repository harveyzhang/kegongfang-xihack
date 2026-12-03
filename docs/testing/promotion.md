# 宣传片离线链路与额度口径

宣传片默认 `kgf.promotion.enabled=false`。启用后仅同租户课程创建者可提交；课程必须已发布、真人资产授权仍有效，且已有课程音频或带权利自声明的背景音乐。新任务须显式确认费用，固定请求海螺 10 秒 768P 视频，再以本地 FFmpeg 配入选定音轨。素材未经过真实音乐许可审核，也不自动公开传播。

## 状态与恢复

- `submitting`：先持久化额度预留和尝试编号，再调用供应商。进程中断后没有任务回执的记录显示为 `unknown`。
- `unknown`：创建结果不明，禁止自动或显式重发；需要人工核对供应商回执。若已有任务编号，使用原编号刷新。
- `queued` / `running` / `composing`：沿用原任务查询、下载和合成；已落库的视频缓存可复用。下载为幂等 GET，失败可以重试，不会重新创建收费任务。
- `failed` / `stale`：供应商明确失败，或课程版本/音轨已变化。只有再次确认费用并提交 `newAttempt=true` 才新建。
- `complete`：事务提交后才对外声明完成。明确重新生成时保留旧成片，直到新结果成功提交后再清理旧对象。源缓存清理失败时，将键保留在内部 `cleanupSourceKeys`，下一次新建、完成或显式刷新完成任务时重试；删除成功后才移除指针。GET 只读状态，不触发清理。旧成片对象清理失败仍记录脱敏警告，需人工处理。

`GET /kgf/course/{id}/promotion` 只读本地状态；`POST /refresh` 执行原任务续作；成片仅通过本人权限下的 `/content` 接口提供，不暴露供应商下载 URL 或私有对象键。

## 每日额度与真实调用统计

在 Asia/Shanghai 自然日内，全平台共享视频账号最多预留 5 次宣传片创建，同时保留每租户最多 5 次的上限。全局额度锁覆盖统计、插入额度行、保存任务和事务提交，提交后释放，再调用供应商；跨租户仅统计 `promotion.create` 数量，不读取或返回其它租户明细。租户分段锁保证同租户任务幂等。这些互斥保护仅适用于**单实例**，多实例部署前必须替换为分布式额度互斥方案；不持有数据库事务或全局额度锁跨越供应商调用。

`kgf_ai_run` 中两种 scene 必须区分：

| scene / status | 含义 | 工作台真实调用统计 |
| --- | --- | --- |
| `promotion.create` / `RESERVED` | 发送前的持久化额度占位，失败/不确定也不退还当日名额 | 排除；不是供应商调用证据 |
| `promotion.submit` / `SUCCESS` 或 `FAILED` | 现有 AI Runner 记录的供应商提交结果 | 计入调用次数与配置估算费用 |

额度写入失败时不发送供应商请求。真实调用记录仍遵循现有 Runner 的尽力记录边界：如果供应商已经接受请求但本地回执未成功持久化，不能自动重建，需要核对任务编号。工作台只汇总 `SUCCESS` / `FAILED`，不把 `RESERVED` 当成真实调用或费用。

## 离线验证

从 `backend` 运行：

```sh
mvn -Pdev -pl ruoyi-modules/ruoyi-kgf-biz -am -DskipTests=false \
  -Dtest=PromotionServiceTest,PromotionComposerTest,StatRunAccountingTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

服务测试使用 Mock 供应商、对象存储与事务，不证明真实数据库隔离、云存储或供应商质量。合成测试只用 FFmpeg 生成的纯色/纯音样本，验证 10 秒、768P、音视频轨和资源边界；缺少 FFmpeg/ffprobe 应失败，不能跳过后宣称通过。
