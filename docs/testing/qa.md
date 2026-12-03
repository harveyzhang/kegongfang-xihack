# 课程实时问答的本地验证与启用边界

问答代码默认关闭。离线测试使用假供应商响应或回环 HTTP 服务，不证明真实 MiniMax 问答、ASR 或 TTS 已验收；本轮不修改数据库、运行配置或线上状态。

## 配置示例

以下是供部署者审阅的示例，不会自动启用服务：

```yaml
kgf:
  qa:
    enabled: false
    session-budget-yuan: 0.50
    max-sessions: 200
    max-concurrent: 3
```

启用需要单独配置 `kgf.ai.minimax` 已有的能力密钥与 endpoint，以及可用的本地 ffprobe / ffmpeg。密钥只经已有运行环境注入；不要写入仓库。未开启或未配置 CHAT key 时，公开页明确显示不可用。缺少 ASR/TTS key 时对应语音入口不可用。

## 行为边界

- 只有已发布且通过真人资产门禁的课程可创建会话及调用能力；租户取自持久化课程，匿名客户端不能指定 tenant/system prompt。
- 会话 30 分钟失效，每个 IP 同时最多 3 个，每分钟最多创建 3 个；全进程默认最多 200 个、最多 3 个供应商任务并行。
- 付费会话与额度桶默认按 Servlet 的真实连接地址划分，忽略客户端 `X-Forwarded-For` / `X-Real-IP` / `Forwarded`。部署在 Nginx 等反向代理后时，代理后的访问者会共用一个网络桶；需要分开计数时应另行设计显式可信代理名单，不能直接信任任意转发头。
- 同 IP 的所有会话合计每分钟 6 问；每会话最多 12 问和 12 次 ASR。问题最多 500 字符，正文上下文最多 16000 字符，输出最多 1024 tokens / 2000 字符。
- 费用按配置价格保守预留并增加缓冲，失败或取消不退回会话额度；这是服务端估算与次数上限，不是供应商账单余额。会话为单进程内存状态，重启失效；多副本部署前需统一配额存储。
- 文本使用真实 SSE 增量；上游请求不自动重发、不跟随重定向，总时限至多 60 秒，流最多 512 KiB，单事件最多 64 KiB。中断保留前端已接收文字。
- 录音由用户主动许可，先在本地预览，显式发送后才调用 ASR。前后端均限制 30 秒 / 5 MiB；服务端按本地完整解码验证真实时长，不信浏览器声明。
- TTS 仅接受服务器本会话已生成的句段 ID，每段至多调用两次；不会接受任意朗读文本。音频失败不重问，用户可单独重试朗读。
- 新问题、切语言、卸载会取消浏览器请求和播放；SSE 心跳检测断开后停止上游文本流。已被供应商受理的 ASR/TTS 费用不保证能撤销。
- 不存原始录音和前端对话到新业务表；复用现有 AI 调用记录与租户上下文。临时媒体校验文件由既有 Inspector 清理。

## 定向验证

```sh
cd backend
mvn -pl ruoyi-modules/ruoyi-kgf-biz -am test -Pdev -DskipTests=false \
  -Dtest=MiniMaxStreamingClientTest,QaSessionStoreTest,KgfQaServiceTest,KgfQaControllerTest \
  -Dsurefire.failIfNoSpecifiedTests=false
cd ../frontend
pnpm exec vitest run src/api/kgf/qa.test.ts src/kgf/mediaCapture.test.ts
pnpm run build:dev
```

官方协议依据：[MiniMax OpenAI-compatible API](https://platform.minimax.io/docs/api-reference/text-openai-api)，使用 `stream=true`、`choices[].delta.content`、`reasoning_split=true`、`stream_options.include_usage=true`、`max_completion_tokens`；不展示推理字段。
