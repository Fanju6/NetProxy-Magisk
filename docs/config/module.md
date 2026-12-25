# netproxy.json

`netproxy.json` 是宿主设置的持久文件，位于：

```text
/data/adb/netproxy/config/netproxy.json
```

Windows 对应 `%ProgramData%\NetProxy\config\netproxy.json`，Linux 对应 `/var/lib/netproxy/config/netproxy.json`。三端均支持开机自启，支持按 Wi-Fi 名称切换策略。默认出站模式位于 [sing-box 主配置](./singbox#出站模式)。

默认内容：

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

## 基础配置

### `api`

管理 API 的监听地址、Bearer 密钥和 CORS 来源。「设置 → 服务与更新 → 后台 API 设置」只更新监听地址（含端口）和密钥，保留 CORS。服务重新监听后，在「管理器连接」填写可访问的新地址与密钥。`0.0.0.0` 是监听地址，不是管理器的连接地址。默认配置及安全边界见 [HTTP API](/config/http-api)。

### `auto_start`

开机是否自动启动服务：`true` 启用，`false` 禁用。默认值为 `false`。桌面系统后台由操作系统管理，此开关决定后台启动时是否同时启动代理内核。单独保存不会启动、停止或重载当前内核。

### `traffic_statistics`

是否按应用、域名和节点记录流量统计，默认 `true`。通过管理器的「流量统计」菜单或 `netproxy/traffic_statistics` 分区保存 `{"traffic_statistics": false}` 即可暂停，立即生效，无需重启内核。暂停不会删除历史记录，清空统计也不会修改开关。统计数据保存在 `data/usage.db`，保留当月及之前两个月。

### 节点选择

- 策略组在原生 `config/singbox/config.json` 中定义，选择由核心缓存持久化。
- 订阅更新后手动节点消失时回退到同组 Auto，不会回退到 `direct`。

管理器在服务停止时也可保存选择，启动后自动应用。服务运行时通过 API 切换；若切换失败，已保存选择仍保留，命令会明确报告运行时未同步，不会自动重载核心。

## Wi-Fi 自动策略

- `wifi.enabled=false` 关闭策略，`true` 启用；关闭不清空名单或改变名单模式。
- `wifi.mode="blacklist"` 绕过黑名单 Wi-Fi，`"whitelist"` 仅对白名单 Wi-Fi 使用基础模式。
- `wifi.blacklist` 与 `wifi.whitelist` 独立保存为 JSON 字符串数组，如 `["家庭 Wi-Fi", "Office"]`，名称精确匹配并保留空格、大小写和逗号。
- `wifi.proxy_on_non_wifi=true` 表示非 Wi-Fi 网络使用基础模式；`false` 表示使用 Direct，策略关闭时忽略此项。

Wi-Fi 自动策略只改变运行时实际模式和 DNS 接管参数，不覆盖主配置的 `experimental.clash_api.default_mode` 或保存的入站偏好。Worker 按实际出口读取 SSID；绕过网络需要主配置首条为 `Direct` 直连规则。DNS 参数变化时会原位重载，其他情况只按需切换模式。

完整触发规则与排查方法见 [Wi-Fi 自动策略](/guide/wifi-policy)。

## 修改与检查

通过 `/api/v1/configs/netproxy` 读取或替换整份 JSON。只修改一项时，使用 `netproxy/api`、`netproxy/wifi`、`netproxy/auto_start` 或 `netproxy/traffic_statistics`，候选内容仅包含对应的顶层字段。分区必需，不能用 `{}` 删除或携带其他顶层字段。原生策略组的运行时选择使用策略组 API。

配置 API 返回 `content` 和 `revision`。各配置分区各自使用独立 revision；保存时在同一个 `netproxy.json.lock` 内合并最新文件，保留其他分区。同分区冲突返回 `config.conflict`，需要重新读取，不能借用新 revision 重试旧草稿。

节点和订阅不保存在 `netproxy.json`，而是在 `data/catalog/` 中维护。
