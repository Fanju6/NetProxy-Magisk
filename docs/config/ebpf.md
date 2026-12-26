# eBPF 原生参数

适用于 Android 和 Linux（实验性），Windows 只支持 [TUN](/config/tun)。在 **设置 → 高级配置 → 入站设置** 切换到 eBPF 前，先确认设备支持所选数据路径。

## 默认参数

以下是 `config/singbox/inbound.json` 中的 Android 分区。Linux 不预填 `shared.interface`。默认只有本机路径启用，共享网络需另行开启。

```json
{
  "ebpf": {
    "type": "ebpf",
    "tag": "netproxy-in",
    "network": ["tcp", "udp"],
    "udp_timeout": "5m",
    "tc_priority": 1,
    "local": {
      "enabled": true,
      "data_plane": "socket_assign",
      "dns_mode": "respect_policy",
      "ipv6": false,
      "bypass_private_address": true,
      "bypass_rule_set": ["geoip/cn"]
    },
    "shared": {
      "enabled": false,
      "data_plane": "socket_assign",
      "dns_mode": "hijack",
      "interface": ["wlan2"],
      "ipv6": false,
      "bypass_private_address": true,
      "bypass_rule_set": ["geoip/cn"]
    }
  }
}
```

`type` 固定为 `ebpf`，`tag` 固定为 `netproxy-in`。`network` 可只选 `tcp` 或 `udp`。`tc_priority` 用于协调同一接口上的 TC filter，通常保持默认值。

## 数据路径

至少开启 `local.enabled`（本机）或 `shared.enabled`（共享网络）中的一项。关闭的路径保留偏好，但不会把其筛选参数交给内核。

| `data_plane` | 适用路径 | 条件 |
| --- | --- | --- |
| `socket_assign` | 两者默认 | 需要网络命名空间、veth、透明 socket 和策略路由等能力；本机跟随默认出口，共享侧可支持非以太网接口 |
| `cgroup` | 仅本机 | 在 socket 阶段接管，要求 cgroup v2 和对应 hook。可选的 `cgroup_path` 必须是绝对路径 |
| `packet_rewrite` | 仅共享 | 要求以太网帧，适用于普通热点或 LAN 下游 |

省略或留空 `data_plane` 时使用 `socket_assign`。能力不足不会自动切换。通过管理器从 `cgroup` 切换到 `socket_assign` 会移除 `cgroup_path`。

启用共享网络时，`shared.interface` 至少填写一个真实下游接口，不能填回环接口。`wlan2` 只是 Android 模板中的偏好，不是所有手机的热点接口。

### 默认上游接口（高级）

`shared.allow_default_upstream_interface` 默认 `false`：已配置的共享接口成为默认上游时暂时停止共享挂载，恢复为下游后重新挂载。

仅当客户端与上游路由器共用一个接口、并将本机作为网关时，才按需开启。开启后，该接口成为默认上游时仍接管来自其他设备的共享流量；本机流量仍由 `local` 控制，仍须填写 `shared.interface`。管理器入口位于入站页的“高级设置”。

此项不会开启转发、同接口防火墙转发、NAT、DHCP、IPv6 RA 或热点；绕过的 IPv4 流量通常还需要系统配置 SNAT/masquerade，接入点也须允许客户端互通。普通热点与默认上游使用不同接口时无需开启。

## DNS、IPv6 与绕过

本机和共享网络各自设置 `dns_mode`、`ipv6`、`bypass_private_address`、`bypass_rule_set`、`bypass_port` 与 `bypass_port_range`：

- `hijack`：优先接管可见的 TCP/UDP 53 流量。
- `respect_policy`：先应用该路径的筛选与绕过策略，再接管 DNS；这是本机默认值。
- `off`：不由该路径接管 DNS。

`ipv6: false` 仅绕过该路径的 IPv6，不关闭系统 IPv6。两条路径默认都不接管 IPv6。`bypass_rule_set` 默认引用 `geoip/cn`，只使用可提取的 IP CIDR；命中流量不会进入普通路由，`Proxy` 模式也不能覆盖提前绕过。

`bypass_port` 使用数字数组，例如 `[22, 443]`；`bypass_port_range` 使用字符串数组，例如 `["1000:2000"]`，不是逗号文本。

eBPF `udp_timeout` 默认 `5m`，最小为 `5s`；可使用时长字符串或以秒为单位的 JSON 数字。此下限不适用于 TUN。

## 原生筛选

Android 本机支持 `include_uid`、`exclude_uid`、UID range、`include_android_user`、`include_package` 和 `exclude_package`。共用 `app` 开启时可叠加原生 UID/range，排除优先，UID 0 也可手动加入或排除；原生 package/user 筛选需关闭共用策略后使用。

共享网络支持 `include_source_cidr`、`exclude_source_cidr`、`include_mac_address` 和 `exclude_mac_address`，排除优先。共用应用名单只筛选本机应用，不用来识别热点客户端。

## 能力探测

在入站设置中运行 eBPF 诊断，第三方客户端可调用 `POST /api/v1/diagnostics/ebpf`。诊断检查配置对应的内核能力，不代表已经挂载或接管流量。实际结果以启动日志与[请求记录](/guide/activity)为准。
