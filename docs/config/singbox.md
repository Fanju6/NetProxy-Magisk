# sing-box 配置与运行时

要修改内核行为，打开 **设置 → 高级配置 → 内核配置**。主配置保存在 `config/singbox/config.json`，其中已包含 `Proxy`、`Auto`、`direct`、`block` 四个出站。资源页提供节点，不会替你生成这些策略组。

## 选对编辑入口

| 要修改的内容 | 修改位置 |
| --- | --- |
| DNS 服务器和解析顺序 | `dns` |
| 路由、规则集、默认出口 | `route`，常用规则可直接用[代理规则](/config/routing) |
| 选择器、自动测速、其他出站 | `outbounds`，也可用[策略组编辑器](/config/policy-groups) |
| 额外的 mixed、HTTP 等入站 | `inbounds`，与[受管入站](/config/inbound)分开 |
| 控制接口、缓存 | `services` 和 `experimental` |
| 下载规则等使用的 HTTP 客户端 | `http_clients` |
| 日志级别 | `log` |

分区是同一文件的编辑视图。例如 DNS 编辑器只接受 `{"dns":{...}}`，不能同时提交 `route`。对于可删除的主配置分区，`{}` 表示移除该分区，不等于 `null`。要同时改多个分区，请使用「完整配置」。

保存前会结合资源和受管入站校验。若其他客户端已修改同一分区，重新读取后再合并，不要直接覆盖。

## 运行时配置从哪里来

| 来源 | 加入运行时的内容 |
| --- | --- |
| `config/singbox/config.json` | 主配置中的 DNS、路由、出站、独立入站和控制接口 |
| `config/singbox/inbound.json` | 当前选中的受管入站和应用策略 |
| `data/catalog/` | 本地分组与订阅对应的 Provider |

后台在启动或重载前生成一份 `runtime/config.json`。它是**只读结果**，不要当作主配置导回。直接导回会重复定义受管入站或资源。

替换整份配置前请备份。不要重复定义受管 TUN、eBPF，或占用 `netproxy-in` 标签。保留唯一的 `type: "api"` 服务、有效的监听地址、端口和非空密钥；保留 Clash API 供模式控制使用。[管理 API 与内核 API](/config/http-api)互相独立。

## 出站模式

`experimental.clash_api.default_mode` 省略时默认为 `Rule`。仪表盘按原名显示配置里的模式，实际行为由 DNS 和路由中的 `clash_mode` 条件决定。只改名称不会生成相应的规则。

手动切换会保存默认模式。[网络匹配](/guide/wifi-policy)只改变实际使用的模式，不写回默认值。两者不同时，先检查当前网络。

## 规则集

`route.rule_set` 支持 `inline`、`local` 和 `remote`。内置的远程规则使用 `initial_path` 指定随程序提供的初始文件；`./rules/remote/` 在运行时映射到安装包的 `defaults/rules/remote/`。在线更新写入内核缓存，不改安装包。

新增远程规则集时，确保首次启动能下载，或提供有效的初始文件。替换规则集标签后，也要检查 TUN 的地址规则集和 eBPF 的 `bypass_rule_set` 是否仍引用原标签。

## 日志

默认 `log.level` 为 `warn`，排障时可临时改成 `info`。`output` 省略或使用 `stderr`。内核日志和后台日志分别在数据目录的 `logs/sing-box.log`、`logs/service.log`。分享前优先在 **设置 → 日志** 导出脱敏诊断包。

默认配置参考 [CHIZI-0618 的上游配置](https://gist.github.com/CHIZI-0618/35f59df7b17bf66ea988d775aaf76152/a950e96dbe9bea70a1cd7905c9d74b21bf0d86a0)。
