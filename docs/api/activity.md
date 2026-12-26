# 连接与流量统计

连接快照来自内核，历史统计由 `netproxyd` 持久化。两者都可能包含访问目标和应用信息，不要记录完整响应。界面操作见[请求与流量统计](/guide/activity)。

## 订阅连接快照

`GET /api/v1/events?topics=connections` 显式订阅连接快照。省略 `topics` 时只推送状态、实时流量、策略组和订阅，不含请求。事件名为 `connections`，每次都替换旧列表，不在客户端累加。

- `online` 表示已接通内核连接流。未接通时列表为空。变化时约每秒推送一次。
- `total` 为活动连接数。`items` 先列活动连接，后列最近关闭的连接（至多 1,000 条）。`closed_at_ms` 为 0 表示活动中；时间为 Unix 毫秒，上传和下载是累计字节数，速率为最近一秒的字节数。
- 这里只显示核心已跟踪的连接，不是 HTTP 抓包，不解密 HTTPS，不记录请求正文。应用归属取决于平台权限和内核识别结果。默认开启 `route.find_process`。升级时，服务端仅向已有的 `route` 对象补充缺失的 `find_process: true`，显式配置的 `false` 会保留。未识别的应用或域名按未知汇总。
- `DELETE /api/v1/connections/{id}` 断开单条，`DELETE /api/v1/connections` 断开全部，均不带请求体。后者不受当前搜索条件限制。核心不可用时返回 `502 connections.unavailable`。

浏览器使用带 Bearer 请求头的 `fetch` 读取事件流，解析和重连示例见[实时事件](/api/events)。

## Tailscale 组网

先在[组网页面](/guide/tailscale)启用端点并启动服务。以下操作只针对 `netproxy-tailscale`，不接受自定义端点标签。

| 请求 | 用途 |
| --- | --- |
| `GET /api/v1/tailscale` | 当前快照。查看 `state`、网络名 `network`、本机 `self` 和其他设备 `peers` |
| `POST /api/v1/tailscale/session` | 发送 `{}` 发起浏览器认证，再查询快照获取 `auth_url`。也可以在请求体中传 `auth_key`，仅限尚未登录的设备 |
| `DELETE /api/v1/tailscale/session` | 无请求体，退出登录，不关闭组网开关 |

会话操作返回 `accepted: true` 表示已提交，不代表已登录。`NeedsLogin` 时由用户打开登录链接，`Running` 时显示设备。端点或服务不可用时返回 `502 tailscale.unavailable`。登录地址、设备名和 IP 都是敏感信息，不要记录或缓存响应。

认证密钥仅通过 JSON 请求体传递，不能放在 URL 中。密钥登录会重载运行实例，不修改主配置。若快照同时返回 `key_auth: true` 和 `NeedsLogin`，可提示用户检查密钥或改用浏览器。设备名称通过主配置端点的 `hostname` 设置，不属于登录参数。

## 查询历史流量

以下示例复用[配置写入示例](/api/#修改配置)中的 `request`。查询当前周 `example.org` 的统计：

```js
const query = new URLSearchParams({
  period: 'week', offset: '0', dimension: 'domain', value: 'example.org'
})
const usage = await request('/traffic/usage?' + query)
```

`period` 为 `day`（默认）、`week`（周一起）或 `month`；`offset` 为向前偏移的周期数，0 表示当前周期。可同时传入 `dimension`（`app`、`domain` 或 `node`）和 `value` 精确筛选，空值表示未知。日期按服务端本地时区计算。

`total` 和 `direct` 分别为总量和直连量，按最终出站类型区分。`bars` 按时间顺序返回一天 24 个小时或一周、一个月内的逐日数值；`apps`、`domains`、`nodes` 分别返回总量最高的 100 项。字节只计算内核能观测到的连接流量，不等同于设备网卡或运营商计费。统计不是从订阅额度推算的。

仅在本机保存按小时、应用、域名和出口聚合的计数，保留本月及前两个月。每天最多保留 8,192 种明细组合，超出后新增组合归入未知，仍计入总量。约每分钟批量写盘，正常退出时刷盘。异常终止可能损失未写入的数据；断线期间已被内核淘汰的短连接无法追溯。

## 暂停记录与清空历史

`usage.enabled` 表示是否开启统计。暂停不会删除已有记录。下面的示例只修改统计开关，不停止内核：

```js
const path = '/configs/' + encodeURIComponent('netproxy/traffic_statistics')
const { revision } = await request(path)
await request(path, 'PUT', {
  revision,
  content: JSON.stringify({ traffic_statistics: false })
})
```

`DELETE /traffic/usage` 无请求体，会清空**全部时段**的统计，不受当前筛选限制，也不改变开关。执行前应向用户确认。
