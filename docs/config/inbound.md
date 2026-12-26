# 入站配置

在 **设置 → 高级配置 → 入站设置** 选择哪些流量进入 sing-box。默认使用 **TUN**，出现启动错误时不会自动切换另一种后端。只想按应用选择时，直接看[应用代理](/guide/transparent-proxy)。

| 平台 | 入站后端 | 应用匹配 | 特有设置 |
| --- | --- | --- | --- |
| Android | [TUN](/config/tun)、[eBPF](/config/ebpf) | 按 Android 用户和包名解析 UID | Root 进程、共享网络 |
| Windows | TUN | 可执行文件名 | 严格路由，不支持自动重定向 |
| Linux | TUN、实验性 eBPF | 可执行文件名 | TUN 默认开启严格路由和自动重定向 |

## 切换入站

支持两种后端的平台会分别保存参数。切换时直接使用目标后端已保存的参数，不会把一套设置转换成另一套。

- 停服时保存不会启动代理。运行中编辑未启用的后端也只保存。
- 运行中切换会短暂断开连接。后台先检查候选配置，再停止旧内核并启动新内核；失败时尝试恢复原配置和实例。
- 如果无法确认旧接管已清理，会中止切换。先查看运行日志，按提示重启设备，不要同时启动另一套透明代理。

## 文件与分区

`config/singbox/inbound.json` 是 NetProxy 管理的入站设置，不能直接作为 sing-box 主配置使用。`backend` 选择 `tun` 或 `ebpf`，对应对象中的 `type` 与分区相同，`tag` 固定为 `netproxy-in`。同名标签和额外的受管 TUN、eBPF 入站不要再写进主配置。

用 `GET /api/v1/configs` 获取当前平台的可编辑目标。`inbound` 是整份文件，`inbound/backend`、`inbound/app`、`inbound/tun` 等分区只提交同名字段，如 `{"backend":"tun"}`。分区不能用空对象删除。只读的 `runtime/config.json` 用于核对最终生效配置。

服务状态中的 `configured_backend` 表示已保存的选择，`active_backend` 表示已确认的运行实例。后者为 `null` 时不能用前者推断实际后端。

## 共用应用策略

`app.enabled` 默认关闭。黑名单使用 `bypass_apps`，白名单使用 `proxy_apps`。Android 黑名单示例：

```json
{
  "app": {
    "enabled": true,
    "mode": "blacklist",
    "proxy_apps": [],
    "bypass_apps": ["0:com.example.app", "10:com.example.app"]
  }
}
```

- Android 按 `用户ID:包名` 保存，每次生成配置时重新解析 UID。可与原生 UID 范围叠加，排除优先；不能与原生 package/user 筛选混用。名单只筛选本机应用。
- Windows 和 Linux 保存可执行文件名，如 `browser.exe`。后台在运行时加入直连规则，不改写主配置。
- eBPF 的 `respect_policy` 先应用筛选，`hijack` 优先接管 DNS。系统代发 DNS 时，实际 UID 可能不同于前台应用。

## Root 进程

仅 Android 支持 `root_policy`。这里的 Root 是 UID 0 的进程，不是 Android 用户 0，也不是所有系统应用。

| 选择 | `root_policy` | 行为 |
|---|---|---|
| 默认 | `default` | 不干预 UID 0，沿用应用与原生筛选 |
| 接管 | `include` | 在 UID 筛选中接管 Root 进程，覆盖 UID 0 的排除设置 |
| 绕过 | `exclude` | 在 UID 筛选中排除 Root 进程，与应用代理模式无关 |

全新安装为 `include`。它独立于应用白名单，只影响本机 UID 筛选，不覆盖接口和地址筛选。仅启用共享网络时不生效。手动设置 `include_android_user` 时，接管 Root 要求其中包含 Android 用户 `0`。
