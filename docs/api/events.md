# 实时事件

`GET /api/v1/events?topics=status,traffic`。主题用逗号分隔。省略 `topics` 默认订阅 `status`、`traffic`、`groups` 和 `subscriptions`，**不包含** `connections`。查看请求时请[显式订阅连接快照](/api/activity)。

使用一个共享连接；最多 8 个客户端，每个缓冲 8 帧，慢客户端可能断开。心跳每 10 秒一次，注释行不算事件。单个事件超过 4 MiB 时改发 api.event_too_large，回读对应列表。

浏览器原生 EventSource 不支持 Authorization 请求头，使用 fetch。以下示例针对 NetProxy 每帧单行 JSON 的协议，保留跨块 UTF-8 与不完整帧。

```js
async function watch(address, secret, signal, receive) {
  const response = await fetch(address + '/api/v1/events?topics=status,traffic', {
    headers: secret ? { Authorization: 'Bearer ' + secret } : {},
    credentials: 'omit', redirect: 'error', signal
  })
  if (!response.ok) throw new Error(String(response.status))
  let pending = ''
  for await (const text of response.body.pipeThrough(new TextDecoderStream())) {
    pending += text
    const frames = pending.split('\n\n')
    pending = frames.pop()
    for (const frame of frames) {
      const [event, data] = frame.split('\n')
      if (event.startsWith('event: ') && data?.startsWith('data: ')) {
        receive(event.slice(7), JSON.parse(data.slice(6)))
      }
    }
  }
}
```

通过 AbortController 取消。临时故障可指数退避重连（例如 1 至 15 秒），401 / 403 不重试。无事件历史、无断点续传。断线即停止显示实时速率，重连后等待新的快照，不假设各主题到达顺序。

## 合并快照

每个事件的 data 行本身是完整响应对象。先检查 schema、ok 和 code。status 为服务状态；traffic.available 为 false 时清空速率，只有 started_at_millis 与 status.core_started_at_millis 相同且非零才能合并。groups 为完整策略组快照，运行时变化可在 40 毫秒窗口内合并。subscriptions 包含全部 Catalog 分组摘要，不含编辑凭据。

`GET /api/v1/service` 和 SSE `traffic` 的 `status` 直接返回 `memory_percent`，表示 sing-box 已用内存占设备总内存的百分比，缺少采样时为 `null`。这与 `/info` 中的 netproxyd 自身运行时内存诊断指标无关。

<!-- api:events -->
