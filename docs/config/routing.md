# 路由与 DNS

**路由目标**决定连接从哪里出去，**DNS 处理**决定域名由谁解析。两者可以不同。只想调整常用分流时，用 **设置 → 代理规则** 即可。

## 添加一条规则

例如，让 `example.org` 及子域名使用指定策略组：

1. 先在 **代理** 页[创建策略组](/config/policy-groups)，确认组里有可用节点。
2. 在 **设置 → 代理规则 → ＋** 选择「域名及子域名」，输入 `example.org`，不带协议和路径。
3. 路由目标选「指定策略组」，选中目标组。DNS 保持「跟随路由」，保存。
4. 确认实际出站模式为 `Rule`，重新发起连接，在[请求详情](/guide/activity)检查匹配规则和出站。

修改已有规则的目标不会改变执行顺序。默认配置把新规则插在模式和 DNS 接管之后、内置站点规则之前。如果使用自定义配置，按「插入位置」选择合适的顺序，避免前面的规则先命中。复杂组合条件用[内核配置](/config/singbox)编辑。

## DNS 处理

| 域名规则的选择 | DNS 行为 |
| --- | --- |
| 跟随路由 | 直连用 `dns-direct`；代理或指定策略组用 `dns-proxy`；拦截则拒绝查询 |
| 代理解析 / 直连解析 | 固定解析服务器，不随路由目标变化 |
| 拒绝查询 | 在 DNS 阶段拒绝 |
| 不修改 DNS | 只改 `route.rules`，保留已有 `dns.rules` |

指定策略组只决定连接出口，**不代表 DNS 也通过该组**。域名规则才有 DNS 选项；按 IP、端口或应用匹配不会改 DNS。Android 应用规则填包名，不加用户 ID。按用户控制接管范围请用[应用代理](/guide/transparent-proxy)。

管理器只联动能唯一配对的简单 DNS 规则。出现冲突时选「不修改 DNS」，再用 JSON 编辑器检查。删除路由时如提示同时删除 DNS 规则，请先确认该解析策略是否还需要。

## 出站模式

| 模式 | 默认配置下的行为 |
| --- | --- |
| `Rule` | 按下方规则分流 |
| `Proxy` | 已接管的连接走 `Proxy` 组，DNS 使用 `dns-proxy` |
| `Direct` | 直连，并临时关闭受管入站的 DNS 接管；内核仍在运行 |

自定义配置要使用网络匹配时，保留 `route.rules` 首条直连规则，放在 `sniff` 和 `hijack-dns` 之前。`outbound` 必须指向实际的直连出站。

```json
{ "clash_mode": "Direct", "action": "route", "outbound": "direct" }
```

## 默认规则的判断顺序

全新安装后，`Rule` 模式未命中用户规则时，按以下顺序判断。

| 匹配项 | DNS | 路由 |
| --- | --- | --- |
| 广告域名 | 拒绝 | 拒绝 |
| AWAvenue | 不单独匹配 | 拒绝 |
| 哔哩哔哩 | 国内解析 | 直连 |
| 非中国区 AI、Google | 代理解析 | 代理 |
| Apple 中国、中国域名 | 国内解析 | 直连 |
| 其他境外域名 | 代理解析兜底 | 代理 |
| 私有 IP、中国 IP | 不按 IP 分流 | 直连 |
| 其他 | `dns-proxy` | `Proxy` |

广告域名使用 `geosite/category-ads-all`；`Ads_AWAvenue` 还包含 IP 条件，只在路由阶段判断。AI 和境外域名分别按 `geosite/category-ai-!cn`、`geosite/geolocation-!cn` 匹配。

默认 DNS 使用真实地址，不使用 FakeIP。`dns-direct` 包含阿里和腾讯，`dns-proxy` 包含 Cloudflare 和 Google。路由在域名规则之后用 `resolve` 的 `route_only: true` 获取 IP 供匹配，再判断私网和国内地址。

## 为什么切到 Proxy 仍有直连

模式只影响进入内核的流量。先查[应用名单](/guide/transparent-proxy)、[TUN 接管范围](/config/tun)或 [eBPF 提前绕过](/config/ebpf)，再查网络匹配与路由顺序。eBPF 本机和共享路径分别配置 `bypass_rule_set`，默认绕过 `geoip/cn`。
