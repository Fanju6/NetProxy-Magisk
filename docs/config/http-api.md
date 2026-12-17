# HTTP API

第三方接入请参见[开发者 API](/api/)及[实时事件](/api/events)。

模块 HTTP API 管理持久配置、Catalog、订阅和服务生命周期。Android 管理器使用此接口，核心停止时仍可读取、编辑和修复配置。

sing-box Service API 默认位于 `127.0.0.1:9090`（`netproxyd` 从 `config/singbox/config.json` 的 `services` 动态读取本地回环端口与密钥），负责核心运行时；模块 HTTP API 默认位于 9091，两者的凭据与生命周期独立。

## 连接与升级

默认地址 `http://127.0.0.1:9091`。官方 Android 管理器通过固定签名的私有 Provider 自动接收地址和密钥，不申请 Root。自定义端口后，可点击仪表盘连接失败卡片填写新的回环 HTTP 地址。

模块与管理器须同步升级并重启。没有 HTTPS 回退，不读取或迁移旧身份目录。首次启动生成 `config/api.json`（0600），以后保留已有配置；格式或权限错误时不会自动覆盖。用 Root 编辑并重启设备生效。示意如下，保留文件内实际生成的密钥：

```json
{
  "listen": "127.0.0.1:9091",
  "secret": "<随机 32 字节，64 位小写十六进制>",
  "allow_origins": []
}
```

- 本机可用 127.0.0.1 或 [::1]。显式改为 `0.0.0.0:9091` 开放所有 IPv4 接口，仅允许回环或私网到私网的访问。Android 仍使用 127.0.0.1。远端填写设备私网 IP 和端口，Host 必须与目标一致。
- 仅在可信网络开启。私网可能包括 VPN、热点等，不等于可信 Wi-Fi。HTTP 无加密和服务端身份验证，链路监听者或抢占本机端口的应用可能取得完整管理权限。不要映射公网；疑似泄露时更换随机密钥并重启。
- 网页另需明确授权，例如 `"allow_origins":["https://panel.example.org"]`，不可使用通配符、路径或尾斜杠。只信任能托管完整管理密钥的网站。CORS 不是鉴权，非浏览器客户端不依赖它。
- 允许匹配来源的 OPTIONS 预检和私网访问预检。浏览器仍可能要求本地网络权限，或因 HTTPS 页面访问 HTTP 的混合内容策略阻止请求。授权来源不能绕过浏览器限制。

## REST 与事件流

所有业务请求使用 `Authorization: Bearer <secret>`，不用 Cookie，不在 URL、日志或公开脚本保存密钥。仅本机无 Origin 的 `POST /api/v1/auth/provision` 可触发 Android 私有交付，响应不返回凭据。

```js
const headers = { Authorization: 'Bearer ' + secret }
const options = { headers, redirect: 'error', credentials: 'omit' }
const info = await fetch(address + '/api/v1/info', options)
if (!info.ok) throw new Error(String(info.status))
const stream = await fetch(address + '/api/v1/events?topics=status,traffic', options)
if (!stream.ok) throw new Error(String(stream.status))
// 按 SSE 帧解析 stream.body，跨数据块保留未完成的帧。
```

浏览器原生 EventSource 不能附加 Bearer，请用 fetch 流。重连后等待完整快照；写入结果未知时回读核对，不自动重发。配置保存沿用 revision。

`service` 与 `status` 事件中的 `core_started_at_millis` 是已验证核心身份；未确认时为 `0`。合并实时流量时须与 `traffic.started_at_millis` 一致，不能把旧核心的流量带到新实例。
