# NetProxy API

使用设备地址和管理密钥直接访问 netproxyd。代理停止时仍能管理配置与资源。默认情况下，9090 是管理宿主，9091 是 sing-box 的运行时接口，不能混用。

[接口参考](/api/reference) · [OpenAPI 3.1.2](/openapi.json) · [连接与安全](/config/http-api)

V9 的宿主配置目标为 `netproxy`、`netproxy/api`、`netproxy/wifi`、`netproxy/auto_start` 和 `netproxy/traffic_statistics`。先读取 `GET /api/v1/info` 返回的 `capabilities` 对象，按 `inbound_backends`、`app_proxy`、`process_proxy`、`auto_start`、`network_matching`、`tun_auto_redirect` 展示功能。

## 首次连接

三端默认使用 `http://127.0.0.1:9090` 和公开密钥 `NETPROXY`。仅显式设置空密钥时可省略 Authorization。`allow_origins` 省略、为空数组或包含 `*` 均允许任意来源。即使只监听本机，能访问此接口的网页也可能管理代理，建议更换密钥并限制来源。详见[连接与安全](/config/http-api)。

Linux 支持 TUN 和 eBPF，Windows 只支持 TUN。三端均支持网络匹配，Android 和 Windows 可通过 `GET /api/v1/network/wifi` 读取已保存的名称。Android 的 `app_proxy` 使用 UID；桌面端的 `process_proxy` 使用可执行文件名。两者共用配置分区 `inbound/app`，桌面名单在生成运行时配置时投影到路由，不改动主配置。

三端使用 `GET /api/v1/apps` 读取 `data.users[].apps[]`，每项包含匹配标识 `identifier`、显示名 `label` 和 `icon_key`。Android 按用户分组，应用代理按 `用户 ID:包名` 保存，支持 `?smart=true`；桌面只返回一个没有用户 ID 的分组，直接用进程名，不加前缀。图标键非空时按需请求 `GET /api/v1/apps/icons/{key}`（同样需要鉴权），返回 PNG；无图标或返回 404 时使用占位图，不能因此隐藏应用。旧版平台专属清单与图标地址已移除，请同步更新管理器与宿主。

- `GET /updates/latest`：通过 `channel=stable`（默认，正式版）或 `channel=nightly`（测试版）获取 `version` 和数字 `version_code`。仅构建号高于宿主 `/info` 返回值时提示更新；同名测试版也以构建号区分。未知通道返回 400，所选通道的清单不可用时返回 502，不切换到其他通道。接口不下载或执行安装包。
- `PUT /configs/{target}`：以 `{"revision":"读取时的版本","reset":true}` 重置单项。仅支持 `singbox/config.json`、`inbound`、`netproxy/wifi`，路径中斜杠编码为 `%2F`。不可同时提交 content；支持相同请求体的 validate。版本冲突返回 409，不自动重试。
- `POST /service/reset`：**不可撤销**。从 `GET /info` 读取 `data.instance_id`，向用户展示目标设备和删除范围，确认后提交 `{"instance_id":"当前实例 ID","confirm":true}`。停止核心，删除配置、节点、订阅、日志和缓存，恢复默认本地组并关闭开机自启。管理 API 恢复为 `127.0.0.1:9090`、默认密钥 `NETPROXY` 和默认跨域设置。仅本机可直接重连，远程需在设备上重新配置。409 或断连时禁止自动重发。实例 ID 用于防止误操作，不能替代鉴权。

配置表单和 JSON 补全应以 `capabilities.tun_fields` 为准。Windows 和 Linux 返回受管 TUN 的字段白名单；Android 省略此字段，使用内核原生字段。该限制不影响主配置的其他入站。网卡候选项来自同一响应的 `data.interfaces`，由 Android 和 Linux 宿主提供，不读取浏览器或管理器所在设备的网卡。

在可信终端把密钥放入环境变量 `NETPROXY_TOKEN`，不要写进命令历史、查询参数、前端构建产物或公开日志。

```bash
export NETPROXY_API=http://127.0.0.1:9090/api/v1
curl "$NETPROXY_API/info" -H "Authorization: Bearer $NETPROXY_TOKEN"
```

网页应用应使用用户当次提供的密钥，并限制目标地址。跨设备请先设置监听地址和来源白名单。HTTP 不能验证服务端身份或保护传输内容，局域网中的第三方可能获取全部管理权限。已授权的配置读取可包含密钥，禁止记录响应正文。

## 调用约定

- 请求和响应使用 UTF-8；JSON 请求体上限 4 MiB。不要重复传参、提交未知字段或 null。无参数操作省略正文或发送空对象。
- GET 读取，POST 创建或执行动作，PUT 设置目标值或完整替换，PATCH 只更新所给字段，DELETE 删除。空字符串、false、0 和缺失字段不同。
- 响应固定为 `schema`、`ok`、`code`、`message`、`data`。检查 HTTP 状态和 schema=1，再检查 ok 与 code。不要解析中文 message。成功的图标、诊断包和 [SSE](/api/events) 不采用普通 JSON 响应。
- 查询使用 URLSearchParams；路径参数单独编码。配置目标 `netproxy/auto_start` 是一个路径段：`netproxy%2Fauto_start`，不是设备路径。
- 开启订阅编辑、节点详情、分享与配置读取时按敏感数据处理。不要把这些结果放入公共缓存或上报。
- 数字时间以字段单位为准，核心身份为 Unix 毫秒；订阅计划时间字符串按服务端返回的时区解析。大计数器可能超过 JavaScript 安全整数，精确统计应使用无损 JSON 解码。

## 修改配置

先读 `GET /configs` 取得目标，检查 editable。在保存前使用同一份 revision 校验。revision 是不透明字符串，不等于资源的数字修订号。

```js
async function request(path, method = 'GET', body) {
  const headers = secret ? { Authorization: 'Bearer ' + secret } : {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const response = await fetch(address + '/api/v1' + path, {
    method, headers, body: JSON.stringify(body), credentials: 'omit', redirect: 'error'
  })
  const result = await response.json()
  if (!response.ok || result.schema !== 1 || !result.ok) throw new Error(result.code)
  return result.data
}

const path = '/configs/' + encodeURIComponent(target)
const original = await request(path)
const draft = { revision: original.revision, content: await edit(original.content) }
await request(path + '/validate', 'POST', draft)
await request(path, 'PUT', draft)
```

这里的 address 是不含路径的设备地址，edit 由客户端实现并等待用户确认。409 时保留草稿、重新读取并比较，不自动覆盖。连接中断不会撤销已接受的写入，参见[错误恢复](/api/errors)。

## 选择与更新

先读策略组。只对 selectable 的组提交组内成员，运行时必须使用当前核心实例时间，停止时只在 can_select_offline 为真时传 0。测速 202 只代表接受请求，结果可能来自缓存。

订阅更新有可能已写入本地但尚未同步运行时。批量更新需检查失败项；取消操作返回 requested，不代表已终止。不要盲目重新提交。
