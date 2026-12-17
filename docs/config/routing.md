# 路由与 DNS

NetProxy 的分流行为由四层共同决定：

1. 主配置 `experimental.clash_api.default_mode` 与规则的 `clash_mode` 条件。
2. sing-box 路由规则与规则集。
3. 所选入站的应用、接口和地址筛选；eBPF 的本机/共享网络提前绕过或 TUN 的原生路由范围。
4. Wi-Fi 自动策略对运行时模式的临时评估。

## 出站模式

保留配置升级时，可选模式仍由原有主配置决定。自定义模式按原名显示。

### `Rule`（规则）

默认模式。由 sing-box 路由规则决定哪些流量直连、代理、拒绝或交给指定出站。默认 DNS 和路由规则均会拦截广告，并保留优先级更高的本地直连和代理规则。

### `Proxy`（代理）

将进入 sing-box 的流量交给代理出站，适合测试节点或判断规则问题。eBPF 启用路径的 `bypass_rule_set` 或 TUN 的 `route_exclude_address` 等绕过仍会生效。

### `Direct`（直连）

全部直连，常用于临时停用代理。

## 自定义分流

在「设置 → 代理规则」点击「+」，选择代理、直连、拦截或指定策略组。编辑已有规则也可以更改路由目标，规则的执行顺序不变。保存直接修改 `config/singbox/config.json` 的 `route.rules`。IP、应用和端口只决定连接出口，不改变 DNS。

域名规则支持独立设置 DNS。默认「跟随路由」：直连使用 `dns-direct`，代理和指定策略组使用 `dns-proxy`，拦截使用 `reject`。也可固定选择「代理解析」「直连解析」「拒绝查询」，或选「不修改 DNS」保留现有 DNS 配置。指定策略组控制连接出口，并不改变代理 DNS 自身的出口。

不适用 DNS 的匹配条件不显示此项，缺少对应服务器时不提供相关选项。管理器只联动能确认配对的规则；有冲突时请选择「不修改 DNS」，或到 JSON 编辑器调整现有规则。删除路由规则时，如能确认同方向的唯一简单 DNS 配对，会提示一并删除；独立 DNS 策略不会自动删除。

默认路由将新规则放在模式和 DNS 接管之后、内置广告与站点规则之前。自定义路由无法自动定位时，可在弹窗的「插入位置」按实际执行顺序选择某条规则之前或最后；前面的规则可能先匹配，其他规则不会被重新排序。若保存前路由已被更改，重新加载后需要再选位置，其他草稿内容保留。多条件或高级规则仍用 JSON 编辑器。删除策略组前，先修改仍指向它的路由规则或默认出站。

「安卓应用」可以选择已安装应用，也可填写完整包名，例如 `com.android.chrome`，每行一个，不加用户 ID。路由只处理已经被入站接管的流量；需要按 Android 用户控制接管范围时使用「应用代理」。

希望按地区和流媒体、AI、社交等业务单独选择出口时，可以阅读[策略分组配置教程](/config/policy-groups)，从零建立地区选择器、业务选择器和对应路由规则。

## eBPF 提前绕过

以下只展示 `inbound.json` 中的绕过字段，编辑时保留其他原生参数：

```json
{
  "ebpf": {
    "local": { "bypass_rule_set": ["geoip/cn"] },
    "shared": { "bypass_rule_set": ["geoip/cn"] }
  }
}
```

两项分别控制本机和共享网络，只对对应启用的数据路径生效；多个规则集使用 JSON 字符串数组。只有可提取纯 IP CIDR 的规则集会被 eBPF 使用。提前绕过的流量不会进入 sing-box，因此不会再经过普通路由规则。测试代理模式的路由行为时清空实际启用路径对应的规则集并重启核心。

应用黑白名单、私网绕过和共享网络来源过滤也可能在进入普通路由前改变流量路径，排障时需要一并确认。

TUN 使用 `route_address`、`route_exclude_address` 及对应规则集等原生字段，不把 eBPF bypass 字段转换过去。TUN 端口绕过使用主配置的 `action: "bypass"` pre-match 规则，必须位于 sniff 等终止 pre-match 的规则之前，详见 [TUN 参数](/config/tun)。

## DNS

eBPF 的 `local.dns_mode` 与 `shared.dns_mode` 分别控制两条数据路径是否接管 TCP / UDP 53：

- `hijack`：接管 DNS 请求，交给 sing-box DNS 路由。
- `respect_policy`：仅在流量通过对应数据路径的 UID、来源和地址策略后接管。
- `off`：不由 eBPF 入站接管 DNS。

本机默认 `respect_policy`，共享默认 `hijack`。TUN 使用自己的 `dns_mode`：默认 `hijack`，也有 `disabled` 与高级 `native`；`dns_address` 默认由上游推导，不能把 native 当作 Android 系统全局 DNS 设置。

sing-box 侧 DNS 服务器、域名解析策略和 DNS 路由位于 `config/singbox/config.json` 的 `dns` 分区。默认 DNS A/AAAA 查询使用真实地址，不使用 FakeIP 地址池。DNS 最终出站由 DNS 配置和核心实际模式共同决定；若将兜底 DNS 设置为直连，解析请求可能不经过代理，这是可预期的配置取舍，不等同于核心故障。

规则模式按自定义域名、广告域名、Bilibili、指定代理站点、Apple 中国和中国域名的顺序匹配。Bilibili 和国内域名直接使用国内 DNS；AI、GitHub、YouTube、Google、Telegram、Netflix 和 Spotify 优先走代理 DNS。其余请求由 `dns-proxy` 兜底，不先查代理再重查直连。

默认 DNS 只用纯域名集。AWAvenue 含有 IP 条件，只在 Route 阶段拦截，因此部分广告域名仍可解析。Route 继续负责域名分流和后续 IP 判断。保留配置升级不会改写已有规则；采用新默认配置时需自行重建旧文件中的自定义分流。

## 排查顺序

1. 查看 `service status` 的实际 `outbound_mode` 与 `active_backend`，未确认后端时不要从模板猜测。
2. 确认当前后端的原生绕过、接口、地址筛选和共用应用名单。
3. 检查主配置所引用的规则集及 `rules/remote/` 是否存在且可读。
4. 检查 `dns` 分区的 DNS 服务器和最终出站。
5. 查看 sing-box 核心日志和管理器中的连接记录。
