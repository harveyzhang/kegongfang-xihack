# OpenAI Next 图片与 Seedance 适配

这是第三方 OpenAI Next 网关适配。默认图片与视频供应商均为 MiniMax；仅在部署者显式修改配置后，通用门面才调用网关。真人形象预设生成已通过 `ImageGeneration` 接入，宣传短片目前按独立业务约束继续直接使用 MiniMax 海螺。

## 已核对与未核对

本轮只读核对了供应商自己发布的接口说明：

- [图片生成](https://openai-next.apifox.cn/514986020e0.md)：`POST /v1/images/generations`，`b64_json` / URL 返回。
- [Seedance 创建](https://openai-next.apifox.cn/516573404e0.md)：`POST /seedance/api/v3/contents/generations/tasks`，首帧使用 `image_url` 内容项。
- [Seedance 查询](https://openai-next.apifox.cn/516574483e0.md)：按任务 ID 查询状态，成功结果中的下载 URL 有有效期。

图片接口说明列出 `gpt-image-2`，也给出 `gpt-image-2.5` 示例；本实现保持现有契约的 `gpt-image-2` 默认值。Seedance 页面示例涉及 1.0、1.5、2.0，**没有证明默认配置 `doubao-seedance-2-5-260628` 当前可用**。没有读取账户模型列表、调用真实供应商或核对实际账单；0.30 元/图、1.00 元/视频秒只是现有契约的估算默认值，不能当作实时价格或模型真实性证据。

## 配置与路由

```yaml
kgf:
  ai:
    providers:
      image: minimax
      video: minimax
    openai-next:
      base-url: https://api.openai-next.com
      api-key: ${OPENAI_NEXT_API_KEY:}
      image-model: gpt-image-2
      video-model: doubao-seedance-2-5-260628
      video-resolution: 720p
      video-ratio: '16:9'
      generate-audio: true
      image-price: 0.30
      video-price-per-second: 1.00
      download-hosts:
        - openai-next.com
        - '*.openai-next.com'
        - '*.volces.com'
```

`image` / `video` 只接受 `minimax` 或 `openai-next`。未知值报错，不会静默换供应商。所有供应商密钥保留在既有受控运行环境，不能放入代码、前端参数或日志。

`VideoGeneration.create` 返回 `minimax:<id>` 或 `seedance:<id>`；后续查询、下载只看原任务前缀，不跟随新的配置。旧无前缀任务按 MiniMax 处理，未知前缀拒绝。成功任务下载不会重新创建生成任务。

## 传输与成本边界

- 图片与视频 POST 均单次提交；超时、HTTP 5xx、429 等失败不会自动重发付费生成。用户重试前应先核实原任务是否已受理。
- OpenAI Next 请求和文件下载均不跟随重定向，认证头不会被转发到另一个目标。
- 下载不带 Bearer，只接受已审核主机上的 HTTPS URL；本地桩测试仅允许显式配置的同源回环 HTTP。新增 CDN 主机需要部署者明确配置。
- Seedance 下载重新查询原任务号，忽略传入 `VideoTask.fileId`，下载地址只能来自上游响应。查询不产生新的付费 Run。
- 下载默认限 100 MiB、总时限 120 秒；JSON 响应默认限 64 MiB。单张图片限 20 MiB，单批累计限 100 MiB。
- 使用 `AiCallRunner` 的租户前置校验与调用记录；不把签名 URL、完整图片/视频或密钥写入错误/输出摘要。费用记录是配置驱动的估算，实际价格与额度尚未验收。

## 本地验证

```sh
cd backend
mvn -pl ruoyi-modules/ruoyi-kgf-biz -am test -Pdev -DskipTests=false \
  -Dtest=OpenAiImageClientTest,SeedanceVideoClientTest,GenerationRoutingTest,AiHttpTransportHardeningTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

隔离测试覆盖协议字段、图像解码、记录估算成本、前缀路由、配置切换后的旧任务、无前缀兼容、不重试生成、不携带 Bearer 下载、重定向拒绝、下载大小限制及输入 URL 注入拒绝。真实模型、生成质量、账户价格、网关 CDN 实际主机和生产可用性仍需单独授权后的真实验收。
