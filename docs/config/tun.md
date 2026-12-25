# TUN 原生参数

三个平台都默认使用 TUN。配置在 `config/singbox/inbound.json` 的 `tun` 对象里。保留 `type: "tun"`、`tag: "netproxy-in"` 和 `auto_route: true`。

## 默认参数

- **Android**：接口 `netproxy`，开启 `auto_redirect`，`include_interface` 默认只有 `lo`，`strict_route` 由内核决定。
- **Windows**：接口 `NetProxy`，开启 `strict_route`，不支持 `auto_redirect`。
- **Linux**：接口 `netproxy`，同时开启 `strict_route` 和 `auto_redirect`。

三端默认地址为 `172.19.0.1/30`，`dns_mode` 为 `hijack`。默认只接管 IPv4。增加 IPv6 地址前先确认系统和上游支持；移除地址不等于关闭系统 IPv6。

Android 和 Linux 可以在入站设置关闭自动重定向，改为只依靠路由接管。绑定接口的应用、共享网络的行为可能随之改变。Windows 和 Linux 可编辑的字段以后台返回的 `capabilities.tun_fields` 为准。

## 常用范围

- **接口**：`include_interface` 指定纳入的接口，`exclude_interface` 再排除不需要的接口。
- **地址**：`route_address` 和 `route_address_set` 指定接管的 CIDR 或 IP 规则集。绕过目标用 `route_exclude_address` 和 `route_exclude_address_set`。
- **设备**：按下游 MAC 筛选时，`include_mac_address` 与 `exclude_mac_address` 只能选一项。
- **DNS**：`dns_mode` 为 `disabled` 时不接管。`native` 不代表 Android 系统全局 DNS。`dns_address` 默认由内核推导。
- **严格路由**：`strict_route` 也影响绑定特定接口的应用。`mtu` 默认由内核决定。

## Android 共享网络

默认的 `"include_interface": ["lo"]` 仅接管手机本机流量，不接管 USB 或热点转发；`lo` 不是只代理 loopback 目标。需要同时接管本机和共享网络时，可保留 `lo` 并加入实际下游接口，或移除此限制以纳入全部接口。电脑已有代理时，可用 `"exclude_interface": ["rndis0"]` 排除对应 USB 共享接口；接口名以设备实际名称为准。电脑使用手机共享 DNS 时，手机代发的 DNS 查询仍属于本机流量。

## 检查与排障

- 默认 `route.auto_detect_interface: true` 用来避免出口回环。修改时需提供有效的出口绑定。
- 自动重定向与非零 `routing_mark` 或 `default_mark` 可能冲突。端口绕过使用主配置的 `action: "bypass"` 预匹配规则，放在会终止预匹配的 `sniff` 等规则之前，不是 TUN 入站字段。
- 保存通过但无法启动时，检查系统的 TUN 与路由支持。Android 自动重定向还要检查 iptables/ip6tables 和 NFQUEUE，Linux 检查 nftables。到 **设置 → 日志** 对照启动时间排查。

切换方式和应用筛选见[入站配置](/config/inbound)。
