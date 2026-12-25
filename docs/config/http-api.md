# HTTP API

第三方接入请参见[开发者 API](/api/)及[实时事件](/api/events)。

Android、Windows 和 Linux 共用 netproxyd 的 HTTP API 管理持久配置、Catalog、订阅和服务生命周期，核心停止时仍可读取、编辑和修复配置。

sing-box Service API 默认位于 9091，负责核心运行时；模块 HTTP API 默认位于 9090，两者的凭据与生命周期独立。

## 连接与升级

「设置 → 服务与更新 → API 管理」有两个入口：

- **连接设置**只改变当前客户端连接的地址和密钥。输入完整地址（如 `http://127.0.0.1:9090`），验证通过后才替换现有连接。服务不可达时仍可使用。
- **服务端设置**修改所连设备的管理 API。可以调整局域网访问、监听端口、密钥和跨域来源。保存后管理器会尝试重新连接；不能确认时，请核对新地址和密钥，不必重复保存。远程关闭局域网访问后，需要从该设备本机管理。

`0.0.0.0` 是监听通配符，不是连接地址。局域网客户端应填写设备的实际 IP。HTTP 不加密，开启局域网访问前请确认网络可信、使用独立密钥，并按需限制网页来源。

默认地址 `http://127.0.0.1:9090`，默认密钥 `NETPROXY`。原生管理器直接使用管理 API，不读取后台凭据文件。自定义端口或密钥后，点击仪表盘的「重新连接」填写回环 HTTP 地址和密钥；验证成功后保存到应用，下次直接使用。模块与第三方客户端也可独立使用。

API 设置与模块设置统一保存在 `config/netproxy.json` 的 `api` 对象中，首次启动从安装包默认文件创建，后续保留用户配置。Windows 通过系统 ACL 保护数据目录，Linux 和 Android 使用文件权限 0600。使用管理员权限编辑后重启宿主。示意如下：

```json
{
  "auto_start": false,
  "traffic_statistics": true,
  "api": {
    "listen": "127.0.0.1:9090",
    "secret": "NETPROXY",
    "allow_origins": []
  },
  "wifi": {
    "enabled": false,
    "mode": "blacklist",
    "blacklist": [],
    "whitelist": [],
    "proxy_on_non_wifi": true
  }
}
```

- 默认密钥公开，同机其他应用也能调用管理接口。建议立即更换独立强密钥（8–256 位英文字母、数字或 `._~+/-`）。监听地址与跨域来源可独立设置。使用公开密钥开放局域网时，能访问接口的其他设备也能控制模块。
- 本机可用 127.0.0.1 或 [::1]。显式改为 `0.0.0.0:9090` 开放所有 IPv4 接口，仅允许回环或私网到私网的访问。三端原生管理器仍使用回环地址。远端 Web 面板或第三方客户端填写设备私网 IP 和端口，Host 必须与目标一致。
- 仅在可信网络开启。私网可能包括 VPN、热点等，不等于可信 Wi-Fi。HTTP 无加密和服务端身份验证，链路监听者或抢占本机端口的应用可能取得完整管理权限。不要映射公网；疑似泄露时更换随机密钥并重启。
- `allow_origins` 省略、空数组或包含 `"*"` 时允许任意来源。可用 `["https://panel.example.org"]` 限定来源，也支持单个通配符，如 `["https://*.example.org"]`。CORS 不是鉴权。
- 显式设置 `"secret": ""` 会关闭 REST 和 SSE 的鉴权，缺失或 null 则拒绝加载。空密钥或公开默认密钥配合通配 CORS 时，能访问接口的网页可以控制模块，即使只监听本机也有风险。
- 允许匹配来源的 OPTIONS 预检和私网访问预检。浏览器仍可能要求本地网络权限，或因 HTTPS 页面访问 HTTP 的混合内容策略阻止请求。授权来源不能绕过浏览器限制。

在线管理面板位于 [netproxy.store/panel/](https://netproxy.store/panel/)，KernelSU 也可从模块内置 WebUI 打开。两者都直连设备，不经网站服务器转发。使用来源白名单时填完整 Origin，不带路径：在线面板以跳转后的地址栏为准（当前为 `https://netproxy.store`），官方 KernelSU WebUI 为 `https://mui.kernelsu.org`（其他管理器请核对实际来源）。文档与在线面板共用 Origin，白名单不能只授权 `/panel/`。只在可信网络使用非默认密钥，不将管理 API 映射到公网。

## REST 与事件流

密钥非空时，业务请求使用 `Authorization: Bearer <secret>`，不用 Cookie，不在 URL、日志或公开脚本保存密钥。模块不会向客户端返回连接密钥。

```js
const headers = secret ? { Authorization: 'Bearer ' + secret } : {}
const options = { headers, redirect: 'error', credentials: 'omit' }
const info = await fetch(address + '/api/v1/info', options)
if (!info.ok) throw new Error(String(info.status))
const stream = await fetch(address + '/api/v1/events?topics=status,traffic', options)
if (!stream.ok) throw new Error(String(stream.status))
// 按 SSE 帧解析 stream.body，跨数据块保留未完成的帧。
```

浏览器原生 EventSource 不能附加 Bearer，请用 fetch 流。重连后等待完整快照；写入结果未知时回读核对，不自动重发。配置保存沿用 revision。

`GET /api/v1/info` 的 `device_ipv4` 优先返回宿主默认网络接口的单播 IPv4，即使该地址不在私网地址段内。其他网卡仅提供私网或链路本地地址作为回退。没有可用地址时省略此字段。该值与客户端连接地址无关，不表示管理 API 允许通过此地址访问。

`GET /api/v1/service` 和 SSE `traffic` 的 `status` 直接返回 `memory_percent`，表示 sing-box 已用内存占设备总内存的百分比，缺少采样时为 `null`。这与 `/info` 中的 netproxyd 自身运行时内存诊断指标无关。

`service` 与 `status` 事件中的 `core_started_at_millis` 是已验证核心身份；未确认时为 `0`。合并实时流量时须与 `traffic.started_at_millis` 一致，不能把旧核心的流量带到新实例。

## 请求与流量统计

管理器入口：**设置 → 网络活动**。所有操作使用同一个管理 API 和鉴权。连接与域名属于敏感信息，不要向不可信网络开放此接口。

### 请求

右上角菜单可筛选活动、已关闭或全部连接，按建立时间、实时速率或累计流量降序排列。速率和流量均为上下行之和，数值相同时新连接在前。搜索和筛选只影响当前列表。

`GET /api/v1/events?topics=connections` 显式订阅连接快照。省略 `topics` 时只推送原有的状态、实时流量、策略组和订阅，不含请求。事件名为 `connections`，每次都替换旧列表，不在客户端累加。

- `online` 表示已接通内核连接流。未接通时列表为空。变化时约每秒推送一次。
- `total` 为活动连接数。`items` 先列活动连接，后列最近关闭的连接（至多 1,000 条）。`closed_at_ms` 为 0 表示活动中；时间为 Unix 毫秒，上传和下载是累计字节数，速率为最近一秒的字节数。
- 这里只显示核心已跟踪的连接，不是 HTTP 抓包，不解密 HTTPS，不记录请求正文。应用归属取决于平台权限和内核识别结果。默认开启 `route.find_process`。升级时，服务端仅向已有的 `route` 对象补充缺失的 `find_process: true`，显式配置的 `false` 会保留。未识别的应用或域名按未知汇总。
- `DELETE /api/v1/connections/{id}` 断开单条，`DELETE /api/v1/connections` 断开全部，均不带请求体。后者不受当前搜索条件限制。核心不可用时返回 `502 connections.unavailable`。

### 流量统计

默认开启，由服务端记录，关闭管理器不影响统计。在 **流量统计 → 右上角菜单** 选择 **开启统计** 或 **关闭统计**，设置在重启后仍然有效。暂停不会删除历史；清空不会断开连接或改变记录开关。

```js
const settings = address + '/api/v1/configs/netproxy%2Ftraffic_statistics'
const { data: snapshot } = await (await fetch(settings, options)).json()
const saved = await fetch(settings, {
  method: 'PUT', headers: { ...options.headers, 'Content-Type': 'application/json' },
  body: JSON.stringify({
    revision: snapshot.revision,
    content: JSON.stringify({ traffic_statistics: true }) // false 暂停统计
  })
})
if (!saved.ok) throw new Error((await saved.json()).message)

const usage = address + '/api/v1/traffic/usage'
const query = new URLSearchParams({ period: 'week', offset: '0', dimension: 'domain', value: 'example.org' })
const { data } = await (await fetch(usage + '?' + query, options)).json()
// data.enabled 表示当前统计状态。清空历史：DELETE /api/v1/traffic/usage，无正文。
```

`period` 为 `day`（默认）、`week`（周一起）或 `month`；`offset` 为向前偏移的周期数，0 表示当前周期。可同时传入 `dimension`（`app`、`domain` 或 `node`）和 `value` 精确筛选，空值表示未知。日期按服务端本地时区计算。

`total` 和 `direct` 分别为总量和直连量，按最终出站类型区分。`bars` 按时间顺序返回一天 24 个小时或一周、一个月内的逐日数值；`apps`、`domains`、`nodes` 分别返回总量最高的 100 项。字节只计算内核能观测到的连接流量，不等同于设备网卡或运营商计费。统计不是从订阅额度推算的。

仅在本机保存按小时、应用、域名和出口聚合的计数，保留本月及前两个月。每天最多保留 8,192 种明细组合，超出后新增组合归入未知，仍计入总量。约每分钟批量写盘，正常退出时刷盘。异常终止可能损失未写入的数据；断线期间已被内核淘汰的短连接无法追溯。
