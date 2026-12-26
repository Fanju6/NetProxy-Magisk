# NetProxy 跨组件架构与契约

本文记录各组件共享的事实源、状态机与实现约束。按改动领域查阅；仓库工作约定见 [AGENTS.md](AGENTS.md)，客户端内部分层见 [管理器架构](src/manager/ARCHITECTURE.md)。

## 系统边界

```text
Android / Windows / Linux / Web 管理器 → HTTP REST + SSE → netproxyd → sing-box
Go 领域函数 → sing-box Service API（核心状态与控制）
Android service.sh / Windows 系统服务 / Linux systemd → netproxyd → 初始化、调度与 HTTP 监听
Android action.sh → bin/netproxyd → 启动宿主及核心，或仅切换核心
```

`netproxyd` 是唯一长期 Go 宿主，负责订阅调度、网络事件、厂商联网修复、统计与 HTTP。停止代理核心不关闭宿主；代理配置错误不应阻断修复入口。

- 日常入口为无参数运行、`stop` 关闭宿主和核心、`check` 离线校验；`install-*` 仅供平台安装器调用，不能作为管理器业务接口。
- 安装器热更新用 `NETPROXY_START=resume` 恢复原运行意图，未运行时保持空闲。`service.sh` 使用 `boot`，仅开机读取 auto_start。
- Root 管理器的 `action.sh` 使用内部启动模式 `action`。宿主未运行时先以空闲模式启动宿主，再请求启动核心（不受开机自启选项影响）；宿主运行时根据实际核心进程通过现有本机 API 启停核心，不关闭宿主。
- 模块、配置、Catalog、运行时、日志、二进制与 `/dev/netproxy` 状态路径统一由 `internal/paths.Layout` 推导。生产代码不得自行拼接这些布局；测试和用户指定的导入、导出、临时路径仍可显式注入。

## 文件布局

- `src/manager` 负责交互，`src/netproxyd` 负责业务和进程；`src/defaults` 只存默认配置、分组和规则；`src/packaging` 提供各平台的安装入口。模块是 Android 的分发形式。
- `InstallRoot` 由宿主程序的 `bin/` 上级目录确定。Android 为 `/data/adb/modules/netproxy`，Windows 为安装目录下的 `app/resources/host/<构建号>`，Linux 为 `/opt/netproxy/host`。Windows 按构建号隔离后台程序，避免 MSI 停服前检查正在使用的旧文件，旧目录随旧包卸载。
- `Home` 仅存用户数据：Android 为 `/data/adb/netproxy`，Windows 为 `%ProgramData%\NetProxy`，Linux 为 `/var/lib/netproxy`。首次初始化才创建默认分组，空 Catalog 也视为已初始化。程序目录中没有可编辑配置。
- `StateRoot` 在 Android 为 `/dev/netproxy`，Windows 为 `Home/runtime/state`，Linux 为 `/run/netproxy`。测试应注入临时路径，不能清理运行实例的锁。
- sing-box 以 `Home/config/singbox` 为工作目录，相对路径 `../../data/singbox/cache.db` 用于内核状态。打包的 `./rules/remote/` 仅在运行配置生成时映射到存在的安装资源，用户自定义路径继续按原生语义解析。

## 事实源

| 数据 | 唯一事实源 | 说明 |
|---|---|---|
| 项目版本 | `VERSION` | 打包时派生客户端、宿主和 Android 模块版本；构建号为提交数 |
| 模块设置 | `Home/config/netproxy.json` | `auto_start`、`traffic_statistics`、`api` 与 `wifi` |
| 配置版本 | `Home/config/schema.json` | 由安装包内置的 `defaults/config/schema.json` 初始化，独立于软件版本 |
| 默认出站模式 | `config/singbox/config.json` 的 `experimental.clash_api.default_mode` | 可选模式来自 route/DNS 规则与默认模式；API 报告运行时实际模式 |
| 设备统计队列 | `data/telemetry/state.json` | 每日去重和离线队列；设备身份由 Worker 从系统派生，不作为用户配置展示 |
| 入站与应用策略 | `Home/config/singbox/inbound.json` | backend、root_policy、app 与 eBPF/TUN 原生对象；只生成当前所选入站 |
| 节点与订阅 | `Home/data/catalog/<group-id>/` | `meta.json` + `provider.json` |
| sing-box 静态配置 | `Home/config/singbox/config.json` | 单一主配置，支持整份或按顶层字段编辑 |
| sing-box 运行时配置 | `Home/runtime/` | config.json；可重建，不由客户端编辑或安装保留 |
| 配置恢复 | `Home/data/transactions/config/` | journal 和回滚快照；恢复完成前禁止保留式升级，不能按缓存清理 |
| 内核状态 | `Home/data/singbox/cache.db` | sing-box 管理，保留配置升级时保留，不属于可清理缓存 |
| 流量统计 | `Home/data/usage.db` | 仅保存 netproxyd 按小时聚合的统计数据，保留当月及之前两个月，不保存请求列表 |
| 可重建缓存 | `Home/cache/android-icons/` | Android 应用图标，不随升级复制 |
| 私有工作区 | `Home/tmp/` | 校验、诊断及安装使用各自随机名称，任务结束立即清理，不随升级复制 |
| 服务状态 | `/dev/netproxy/service.json` | 本次启动周期的状态快照；缺失时按 stopped 处理 |
| 实时核心状态 | Service API / Clash API | 连接、流量、测速和实际选择 |

Android 不建立另一份节点数据库，也不直接修改这些文件。核心状态由 Go 对接 sing-box API。

## 命令入口与脚本布局

- 源码入口 `src/netproxyd/cmd/netproxyd`，模块只打包 `bin/netproxyd` 一个管理二进制。
- 业务接口以 `internal/httpapi` 为准。
- `scripts/` 不承载运行时业务；配置、Catalog、状态和 Service API 业务统一由 Go 实现。
- `/dev/netproxy/daemon.pid` 标识宿主，`.flock` 覆盖整个进程生命周期，`.ready` 标识监听已建立，不代表代理已启动。
- 桌面 MSI 与 Debian 安装器负责收集数据处置选择，随后调用 Go 安装子命令。Android 模块脚本也将安装模式交给 Go；Go 先准备 `.home.pending`，脚本校验通过后再晋升为 `.home`，失败时保留上一个候选。`preserve` 不改动用户数据；`nodes` 重置配置并保留 Catalog 与日志；`fresh` 用平台默认配置和默认分组替换全部用户数据。最终目录通过校验后同卷原子切换，失败时恢复旧目录。
- 在线清除全部数据复用 `fresh` 候选生成和校验。排空请求、暂停调度、在生命周期锁内停止核心并替换受管目录，不动宿主 PID 和锁。启动时先回滚未提交的 `Home/.reset`，已提交的 `Home/.reset-done` 只继续清理。管理 API 重读配置并更换实例 ID。
- V9 正式版是配置版本 1 的起点。首次初始化、全新安装或重置配置时复制内置版本文件；保留升级只读校验。已有 `config/` 或 `data/` 时，版本缺失、损坏或不受支持均拒绝启动，不自动补写，不迁移 V8 或预发布版。sing-box 原生配置不加私有字段。
- 后续破坏性配置变更须在 Go 中加入逐版迁移和回归测试，在事务恢复后、API 开放前迁移。先备份并校验，成功后再提交版本，失败时恢复原配置。

### Shell 约定

- 运行时脚本面向 Android `/system/bin/sh`，只写 POSIX/mksh 可执行语法，不使用 Bash 数组、`[[ ]]`、进程替换或 Bash 专属选项。
- 参数和路径始终双引号包裹；跨进程传递复杂数据时使用文件或 JSON，不使用 `eval` 拼装命令。
- 公共业务能力统一放在 Go；`service.sh` 和 `action.sh` 只做模块管理器桥接，不在 Shell 中复制配置、Catalog、API 或进程管理逻辑。
- 新增可执行文件时同步检查 `customize.sh` 权限列表和模块打包结果。

## Go 宿主

- 允许且仅允许一个长期 Go 后台宿主，复用 Worker 进程身份。HTTP 管理服务、订阅调度、Android 网络监听和设备统计并列运行；调度配置错误不得关闭管理接口。PID 所有权覆盖 HTTP 事务收尾，不能在调度退出时提前释放。HTTP 不执行 CLI 或 Shell，不新增第二个守护进程或代理核心。
- Android 宿主使用稳定的 `/` 工作目录；入口将 `TMPDIR` 指向模块私有 `tmp/`，ART 同步设置 `java.io.tmpdir`。sing-box 仍按静态配置目录解析相对路径，校验候选配置时使用隔离副本。停止命令不依赖工作区可写。
- 只有宿主持有 PID 和生命周期锁、开放 HTTP 前才能回收遗留的 `check-*`、`diagnostics-*`。安装器使用暂存模块的 `tmp/install-*`，切换目录前释放。原子写入在目标同目录创建临时文件；不要将事务、锁、安装备份移入可清理工作区。
- 不迁移旧事务。升级前须在原版本完成所有事务恢复，不可带未完成的 journal 直接替换模块。
- Worker 关停只取消 HTTP 订阅的网络下载阶段；下载完成后的持久事务继续按原有有界上下文收尾，不能以缩短关停时间为由中断提交。Android Worker 默认使用 64 MiB 的 Go 软内存目标，显式 GOMEMLIMIT 优先；目标不包含文件映射或 Java 子进程，不在请求后强制 GC。
- 只有分发构建的 Worker 发送 `device_active`、`core_start`、`core_unexpected_exit`，管理器不接统计 SDK。Android 用户 0 的 Android ID 使用应用命名空间 SHA-256，Windows MachineGuid 和 Linux machine-id 使用分平台的应用专用 HMAC-SHA-256。只在内存缓存派生摘要，失败不回退随机身份。队列不含身份、密钥、名单、节点、日志或错误原文，损坏时不覆盖，上传与系统查询不持锁。设备活跃按北京时间和构建去重，同日重复请求不读盘。仅统计就绪且 PID 一致的受管子进程意外退出，不额外轮询。详见[采集范围](docs/privacy.md#设备与活跃统计)。
- Native JSON 编解码统一使用 Go 标准库 `encoding/json/v2` 与 `encoding/json/jsontext`，依赖严格字段匹配、重复键拒绝和 UTF-8 校验；持久文件与 `schema=1` 输出必须显式传入 `json.Deterministic(true)`，不要回退到 v1 或设置 `GOEXPERIMENT=nojsonv2`。
- `cmd/netproxyd/default.pgo` 只使用真实 Android 上的只读工作负载生成；正式构建保持 `-pgo=auto`，更新 profile 前必须确认不含订阅、节点或设备数据，并对比非 PGO 产物。

## 日志与诊断

- 导出包根目录的 `manifest.json` 是机器可读清单（`product=NetProxy`、`schema=1`），标明后台所在的 `platform`、`arch`、`version`、数字 `build`、构建时 `core_version`、管理器版本与构建号、RFC3339 生成时间和省略条目数。不包含设备标识、网络地址或凭据。README.txt 仅供阅读。
- Native 运行日志固定为 `[timestamp] [LEVEL] [component] [event] [result] [error_code] message`，成功或无错误码时写 `-`；消息必须在落盘前统一脱敏和限长。`logs show service` 的 `entries` 是 Android 展示事实源，不得回退到旧文本猜测。`logs show core` 保持 sing-box 文本，由客户端使用独立解析逻辑。
- 核心日志使用原生 `log.output=stderr`（省略时同样使用内核默认 stderr），Go 将 stdout/stderr 绑定同一个 `0600` 追加文件句柄并禁用颜色；不得让内核另开日志文件或使用随 CLI 退出的管道采集。核心退出后才允许在下次启动前轮转，清空必须截断当前 inode 并删除备份，不能重命名运行中的日志，否则继承句柄会继续写入不可见文件。

## Catalog 与 Provider

```text
data/catalog/
├── default/
│   ├── meta.json
│   └── provider.json
├── <group-id>/
│   ├── meta.json
│   └── provider.json
└── staging/
```

- `default` 是固定本地分组，接收单链接和本地文件导入。
- URL 订阅使用稳定的随机分组 ID；显示名称保存在 `meta.json`。
- `provider.json` 是标准 sing-box Provider 文档，也是节点内容事实源。
- 本地与订阅节点都可直接编辑、导出和删除；订阅再次更新时会按远端内容重新生成该组 Provider。
- `staging/` 用于锁、下载、转换和校验的临时事务。进程崩溃后可清理，业务代码不得依赖其中内容恢复节点状态。

订阅名称留空时创建前使用 URL 主机名，没有主机名时使用「订阅」。响应头中的标题和文件名只作为元数据保存，不改资源名称。

- 本地资源写入在生命周期锁内恢复配置事务；运行中变更 Provider 结构时，同一事务保存原 Catalog 与生效配置。订阅提交在 Catalog 锁内短暂尝试生命周期锁，冲突返回忙。已有 Provider 的内容更新由核心监听，Worker 核对成员。
- Catalog Provider 标签等于唯一资源名称，内部 ID 仅用于目录与业务定位。创建和改名在 Catalog 锁内处理重名；订阅更新不得根据响应头改名。改名会变更节点完整标签，显式引用存在时拒绝改名，运行中改名复用配置事务重载。
- 使用 reF1nd sing-box 的类型定义解析、生成和校验 Provider，不通过字符串替换拼接协议配置。
- reF1nd 依赖版本必须与打包的 sing-box 内核兼容；升级时同时验证转换 fixtures、Provider 和 Service API。
- Provider 修改必须保持完整校验、稳定 tag、`0600` 权限和原子替换。错误必须返回结构化 diagnostics，不允许空输出加成功退出码。
- 新增协议或修复解析缺陷时补充不含真实凭据的 fixture/golden 测试。
- 运行时只为非空资源投影 Local Provider。内容更新由核心监听，结构变化执行有事务保护的重载。仍被显式引用的资源与节点不允许删除。

## 选择状态

- 策略组定义只存放在 sing-box 原生 `config.json`；实际选择由核心与原生缓存持有。
- 原生 `/policy-groups` 接口以核心为运行态事实源，写入须校验快照的核心实例标识。选择只调用一次核心写入并回读，不保存到 `netproxy.json`，也不在结果未知时重试；测速响应只确认请求已被接受。停止态配置默认值不能当作运行时选中。非实时快照须明确返回 `can_select_offline=true` 才开放停服选择，写入时在锁内再次核对。
- 默认 Proxy 无代理节点时使用 block，不能静默直连。自动测速组仅由原生配置定义。
- Selector 的停服显示和选择使用主配置 `default`；离线选择只清理目标组冲突的 sing-box 缓存项。运行时选择经核心实例回读确认后，原子更新目标组 `default`，不重载。API 显式用实例标识 `0` 表达停服意图，不将失败的运行时操作当作离线写入。Provider 仍存在时，订阅可移除已消失的默认成员，不改写用户配置；显式成员和 Provider 删除保护继续有效。

## 出站模式与网络策略

- 出站模式使用主配置与内核生成的原生列表；默认规则的模式值为 `Rule/Proxy/Direct`，配置、CTL 和 API 使用同一名称，不提供旧名别名。客户端翻译已知模式的显示文案，自定义名称原样显示。模式切换保存默认值，当前 Wi-Fi 绕过策略仍可使实际模式为 `Direct`。
- 出站模式的唯一持久事实源是主配置 `experimental.clash_api.default_mode`；可选列表复用内核 `clashmode.CalculateModeList` 并包含默认模式，使用原生名称，不保留模块字段或固定四模式映射。`service status.outbound_mode` 表示实际模式，`configured_outbound_mode` 表示默认模式，`available_outbound_modes` 表示配置中的模式列表。停止时显示默认模式；运行中 API 不可用时显示 `unknown`。Wi-Fi 策略只修改运行时，不覆盖默认模式。
- 模式保存与网络策略应用按生命周期锁、配置文件锁顺序串行执行；仅有效入站 DNS 参数变化才原位重载，参数不变时通过 API 切换并回读确认。API 失败不得重载兜底，已保存默认模式保留并返回 `mode.runtime_sync_failed`。Direct 必须先于 DNS 劫持路由；运行时将启用的 eBPF 路径 DNS 设为 off、TUN 设为 disabled，不改保存的偏好。启动/重载冻结同一策略生成入站并校准缓存模式，避免启动后再次重载；已开始的重载有界收尾，不被新网络事件取消。
- Wi-Fi 策略在 `netproxy.json` 的 `wifi` 对象中分别保存 `enabled` 开关与 `mode=blacklist/whitelist` 模式、独立字符串数组 `blacklist/whitelist` 和 `proxy_on_non_wifi` 开关；启停与名单模式独立设置，关闭不得清空名单或改写模式。SSID 精确保留空格、大小写和逗号，不读取旧名单字段或将 mode=off 转换为开关。只在策略开启时监听 route/link/address 和 nl80211 事件，按实际出口 station 读取 SSID，不回退到 cmd/dumpsys 文本猜测或定时轮询。未知网络不能当作非 Wi-Fi；开机未知时校准默认模式。只读 `network wifi-list` 经 Go 有界查询已保存名称，不返回密码，不进入遥测，名单落日志与诊断前必须脱敏。

## 订阅事务

订阅更新独立于 sing-box 是否运行：

```text
获取分组锁
-> 创建 staging
-> 条件下载
-> 解析 HTTP Header
-> netproxyd 内部转换
-> Provider 校验
-> 原子替换 Provider 与元数据
-> 通知运行中的 Local Provider
```

下载、转换和校验阶段可以取消，原子提交阶段不可取消。任何失败都保留上一版有效 Provider 和当前选择。核心 ready 时可按设置经本地代理下载；核心停止或代理下载失败时，`auto` 策略允许直连重试。

HTTP 验证器只跟随已接受的 Provider 更新：失败保留原 ETag/Last-Modified，成功 200 替换或清空，304 只更新实际返回的值。跨域后的整个重定向链不得重新携带初始敏感 Header，HTTPS 降级与超过跳数限制均拒绝，不触发直连重试。

Worker 根据各订阅的 `next_update_at` 调度，不依赖 sing-box 和 `crond`；同时通过 netlink 监听 Android 路由、地址和接口变化，再读取 Wi-Fi 与实际出口状态进行策略评估，不得改回文件或定时轮询。运行时进度放在 `/dev/netproxy/subscriptions/`，完成后不作为长期 UI 状态显示。

失败退避按分组独立计算，正常调度和重试取最早截止时间；每轮读取最新启用状态，关闭自动更新或删除分组后丢弃重试。退避仅保存在 Worker 内存，配置唤醒重新计算调度但不提前重试失败分组。

订阅响应头的解析要点：`Subscription-Userinfo` 提供流量与到期，空值（如 `expire=`）表示不适用而非畸形；`Profile-Title` 可能带 `base64:` 前缀或 RFC 2047 编码；`Content-Disposition` 的 `filename` 可能是 RFC 5987 形式，也可能直接携带原始 UTF-8 字节。

## 服务生命周期

服务状态只允许 `stopped/preparing/starting/ready/stopping/failed`。正常启停路径如下，失败可发生在准备或启动阶段：

```text
stopped -> preparing -> starting -> ready -> stopping -> stopped
```

启动流程：

1. 校验二进制、静态配置、Catalog 和活动选择。
2. 装配主配置、Catalog Provider 与唯一受管入站，生成 `runtime/config.json`。
3. 运行 sing-box 配置检查。
4. 启动 sing-box 并等待 Service API 与当前所选入站就绪，记录实际 backend 与实例身份。
5. 校准实际出站模式，消除缓存覆盖并应用当前网络策略，再写入 `ready_at`。

eBPF 与 TUN 只负责透明代理入站。停止服务由 sing-box 关闭并清理当前入站的程序、Map、TC 挂载或 TUN 与路由规则；PID 消失不代表接管资源必然清理。切换不新增 switching 状态，也不创建第二个核心或 Worker。

节点测速不要求正式服务处于 `ready`。服务停止时，Native 只允许启动不含透明代理入站、eBPF/TUN 和 Clash API 的短生命周期 sing-box 会话，使用目标 Provider 快照与随机 loopback Service API 完成测速；会话不得修改正式服务状态、选择状态或 Worker，结束和取消时必须清理进程与临时文件。

- `service status` 的 `configured_backend` 是入站持久选择字符串；`active_backend` 仅在 ready、实际 PID 与启动记录匹配、API 毫秒级启动身份一致时非空，否则必须为 null。不从当前模板猜测旧核心后端，也不增加后端 PID/锁/状态文件。
- 启动只校验当前原生分区；保存分区校验该分区，完整保存校验两套格式，整份 JSON 损坏必须失败。未选分区变化不 reload，停止时保存不启动核心或 Worker。切换后端先停旧实例再启动新实例；强杀或清理未确认时中止并保留 journal，必须设备重启后再恢复，不增加兜底清理。

## 入站与应用策略

- eBPF 与 TUN 都是 sing-box 的入站实现，不是独立代理核心。服务、模式和节点切换文案继续使用“服务”或“sing-box”，不要泛化为“eBPF 服务”或“TUN 服务”。
- `config/singbox/inbound.json` 是 backend、独立 Root 策略、共用 app 策略与两套原生入站参数的唯一事实源，不在 netproxy.json 或客户端偏好中双写。外层固定为 `backend/root_policy/app/ebpf/tun`，两个原生对象的 type 匹配分区、tag 均固定为 `netproxy-in`；主配置不得重复定义受管 eBPF/TUN 或占用该标签。
- `root_policy=default/include/exclude` 独立于 app 开关与名单模式，只投影本机 UID 0，不改原生模板；default 不干预，include 覆盖 UID 0 的原生 UID 排除，exclude 排除 UID 0。空 include 原生表示不限 UID，不得为接管 Root 将其收窄为只含 0；空应用白名单仍可仅接管 Root。原生 include_android_user 通过内核生成排除范围，不能当成 UID include；接管 Root 时该用户范围必须包含用户 0，否则报冲突，不扩大用户范围。仅 eBPF shared 时不应用 Root 策略，也不因该字段变化重载。管理器通用选择即时保存，先提交已确认原生草稿；完整 JSON 编辑入口位于右上角菜单，不在应用列表伪造 Root 条目。
- 唯一核心运行时配置为 `runtime/config.json`，追加当前选择的一个受管入站。切换不转换或清空另一套参数，失败不自动改用另一后端。
- 出厂入站默认选择 TUN，用 `include_interface: ["lo"]` 仅接管本机，不扩大到热点或 USB 转发。保留数据升级不覆盖已选后端或两套原生参数；只保留节点与订阅时恢复出厂入站。
- `ebpf status` 是保存的 eBPF 模板所选能力的预检，TUN 模式也可执行，不代表当前挂载状态。普通 `data.content` 始终是可读诊断，原始 JSON 仅在显式 `--raw` 时作为正文返回；预检通过不能表述为实际接管成功。

### 分应用

分应用配置保存在入站文件的 `app` 对象，`proxy_apps` 与 `bypass_apps` 是严格 `<user-id>:<package>` 字符串数组。Go 通过 Android package service 按用户查询 UID 后合并到所选入站本机的 `include_uid` 或 `exclude_uid`，不写回原生模板。应用安装、重装、UID 变化或用户范围变化后，通过重启或配置 reload 重新解析，不维护模块侧 UID 缓存；不自动加入 UID 0。app 命令和 app 分区保存均通过配置事务应用有效变化，失败回滚；关闭策略、未使用名单或仅 eBPF 共享路径的无效变化不 reload。

app 关闭时保留原生 UID 筛选；开启时合并去重同向 UID/range，保留反向 UID/range 并由内核按排除优先处理，非空原生 package/user 筛选仍拒绝混用。白名单解析后与原生 include UID/range 均为空时，仅在运行时设置 `exclude_uid_range=["0:4294967294"]` 排除全部有效 UID；不能生成空 include 后静默变为全量接管，也不能注入占位 UID。仅启用 eBPF 共享网络时不查询应用 UID，不把本机应用名单当成热点客户端过滤器；eBPF DNS 保持原生 hijack/respect_policy/off 语义，不因应用名单覆盖 DNS 模式。

### eBPF 与 TUN

- eBPF 数据路径由 `ebpf.local.enabled` 与 `ebpf.shared.enabled` 独立启用，选择 eBPF 时至少开启一条；本机 `data_plane` 只允许 `socket_assign/cgroup`，共享网络只允许 `socket_assign/packet_rewrite`。模块两路径缺省均显式投影为 `socket_assign`，不依赖核心的不同默认值；`cgroup` 和 `packet_rewrite` 为手动兼容选择，不接受旧 `tc` 别名或静默回退。禁用路径可保存全部偏好，但运行时只输出 `enabled: false`；`shared.allow_default_upstream_interface` 默认关闭，仅按用户配置允许同一上游接口接管。
- 受管 TUN 固定 `auto_route=true` 与 `auto_redirect=true`，地址必须有效；不额外固定 MTU、stack、strict_route、marks 或 NFQUEUE 默认值。端口 bypass 使用主配置 route 的原生 pre-match 规则，不伪装成 TUN 字段或自动注入第四个 runtime。

eBPF 本机与热点下游接管分别由 `local.enabled`、`shared.enabled` 控制。模板的两条路径都选 `socket_assign`；本机启用并使用 `respect_policy` DNS，共享路径关闭并保存 `hijack` DNS 与 `wlan2` 接口偏好。启用共享网络时必须配置至少一个下游接口。

TUN 使用原生 `include_interface/exclude_interface`、CIDR、规则集与 MAC 筛选，不建立 local/shared/hybrid 映射。默认接口 `netproxy`、地址 `172.19.0.1/30` 与 `fdfe:dcba:9876::1/126`、DNS `hijack`；不输出 stack 或额外默认 MTU/strict_route/marks。目标 sing-box check 不等于设备能力证明，TUN、NFQUEUE、IPv6 TPROXY 与清理仍需真机确认。eBPF 能力探测继续使用 `ebpf status`，不新增 `tun status`。

## sing-box 配置组合

Go 生命周期控制器只将 `runtime/config.json` 传给核心。该只读文档由 `config/singbox/config.json`、内存中的 Catalog Local Provider 定义以及当前后端生成的唯一受管透明代理入站装配而成，不写入独立配置片段。

主配置包含日志、实验特性/Clash API、DNS、用户入站、路由、HTTP Client 和 Service API。Android 的分区是 `GET /api/v1/configs` 返回的逻辑文档，不对应额外磁盘文件；完整编辑入口保留所有受核心支持的字段。运行时文件由 Go 生成并只读展示。

`config read` 返回 `content` 和 `revision`；`config apply/validate --revision <值> <目标> <候选文件>` 检测并发修改。`singbox/dns` 等分区使用带顶层键的 JSON，空对象删除该字段；`singbox/config.json` 替换整份主配置。保存后的 revision 对应本次实际写入内容，不通过无锁重新读取生成。

- 模块设置唯一事实源是 `config/netproxy.json`，顶层固定为 `auto_start`、`traffic_statistics`、`api`、`wifi`，开关使用 JSON boolean，名单使用字符串数组；不读取、迁移或兼容旧格式，缺失或损坏不得回退默认配置。
- sing-box 静态事实源只有 `config/singbox/config.json`。分区编辑由 Go 在配置事务锁内替换指定顶层字段，保留其他字段和数组顺序；客户端使用读取时的 `revision`，同分区冲突返回 `config.conflict`。不能在 Android 中把整份旧快照合并写回。

宿主目标 `netproxy` 读取或替换完整配置。`netproxy/api`、`netproxy/wifi`、`netproxy/auto_start`、`netproxy/traffic_statistics` 只读写各自的同名顶层字段。完整 revision 跟踪整个文件，分区 revision 只跟踪所属分区，不受其他分区变更影响。同分区冲突返回 `config.conflict`；分区不能删除或包含其他顶层字段，写入只在 `netproxy.json.lock` 内合并最新文件，不维护第二份配置或旧格式别名。

入站目标 `inbound` 替换完整五字段包装；`inbound/backend`、`inbound/root_policy`、`inbound/app`、`inbound/ebpf`、`inbound/tun` 分别使用对应顶层键。分区 revision 只跟踪该分区，完整 revision 跟踪整个文件；入站分区不支持空对象删除，所有写入在同一个配置文件锁内合并最新其他字段。

`config list` 的六个入站逻辑目标归类为 `category=inbound`；Prepare JSON 使用 `config` 路径字段与 `backend`。schema=1 字段与类别变化需同步 Shell、Go、Android 与 tests。

- 模块与入站分区都复用 `config read/apply/validate` 和配置事务；不增加 `module/selection`、公共 inbound 命令组或旧 config ebpf 别名。app 增删也共用 `inbound.json.lock`。

## 事务与锁

- Catalog 与配置回滚使用同目录临时文件替换目标，全部恢复成功并记录恢复完成后才删除备份；恢复失败不得清理 journal，否则再次中断可能丢失已恢复的数据。
- Catalog 事务完成后的清理是可重试收尾，不改变已提交或已恢复的结果；必须先删除全部备份再删除完成标记。仍有备份但 journal 缺失时不得猜测事务结果或丢弃备份。
- 配置应用按「生命周期锁 → 固定顺序的配置文件锁」执行。内部选择同步显式复用已持有的配置写入器，不能重复获取文件锁；所有配置写入共享同一路径锁，分应用增删必须在锁内读取最新名单。
- Catalog 等待锁使用调用方 context，分组锁先于根锁。锁文件不保存业务或 owner 状态，互斥由操作系统文件锁保证。

## 安装与热更新

- 保留现有数据时三端均检查配置版本、宿主配置、主配置、入站和资源目录。桌面宿主正常停服后在 `runtime/last-stop` 记录核心状态。仅 MSI、DEB、RPM 确认覆盖升级时由 `install-upgrade` 在数据目录创建 `.upgrade-start`。新宿主持锁后消费一次，仅恢复本次开机且 15 分钟内明确运行的核心，缺失或无效记录保持停止。普通开机按 `auto_start` 处理。
- V9 内核字段升级为已有的 `route` 对象补齐缺失的 `find_process: true`，保留显式的 `false`；同时转换 `route.rules[].match_only` → `route_only` 和 `ebpf.shared.default_interface` → `allow_default_upstream_interface`。预检使用临时副本，宿主恢复事务后持锁逐文件原子写入；无变化不写，新旧字段共存时拒绝覆盖。
- `customize.sh` 在已开机安装时不得提前覆盖 live 模块目录；必须等待管理器写入 `update` 标记后再由脱离安装器 cgroup 的 Shell 完成目录切换。任何校验或切换失败都保留 `modules_update`，交回管理器下次开机处理。保留现有独立数据时不复制用户目录，停服后用新程序复验原配置。
- Google 联网兼容由 Android 宿主负责，开机完成一分钟后或成功热激活后检查，不依赖代理自启或管理器。红魔等只按完整规格删除 `zte_fw_gms` 精确 UID 规则。ColorOS 16 和 17 每分钟只读探测已识别的厂商 BPF 绑定表，原宿主跨 KernelSU 软重启存活时也能发现策略回写；每小时刷新目标，命中后重新核验 UID 归属、前台用户和自动限制标记。缓存不能授权删除。仅处理主用户和确认属于主用户的 999 分身，允许 GSF 与目标应用共享 UID，不处理其他共享 UID、手动策略或 DNS。
- 模块包必须包含 `NetProxy.apk`，由独立 Android 任务通过共享 Action 从当前源码构建，并使用 GitHub Secrets 中的固定密钥签名；不得提交签名材料或手工维护该生成物。安装器校验配置后执行 `pm install -r`，APK 安装失败不卸载应用或清除数据，也不阻塞模块安装。

V9 不读取或迁移旧布局。Android 安装器仅使用独立的 Home，程序目录内存在配置或数据时拒绝覆盖。普通更新保留 Home，安装器不提供破坏性重置选项。管理页单项重置复用带 revision 的配置写入事务；禁止重置管理 API 和 Catalog。候选数据位于暂存程序的私有 `.home`，新宿主首次启动时持锁移入 Home，重置前的独立目录保留为备份。

安装快照与目录切换使用 Go 的生命周期、配置文件和 Catalog OS 锁，分组锁先于根锁；任一锁忙立即中止。Android mksh 调用外部 `flock` 时必须显式传递锁描述符（如 `9>&9`），否则会因 `Bad file descriptor` 回退。目录切换必须保留锁文件 inode，否则等待中的 Go 命令会与新命令使用两套锁。前台准备不停止服务，后台停服或切换失败尝试恢复提交前的 Worker 与服务；原先停止的服务不得自动开启。

## 管理接口

`GET /api/v1/info` 的 `capabilities` 提供 `inbound_backends`、`app_proxy`、`network_matching`、`auto_start` 与 `tun_auto_redirect`，三端按连接宿主能力决定功能，不根据客户端平台猜测。

模块业务 API 返回统一结构：

```json
{
  "schema": 1,
  "ok": true,
  "code": "service.status",
  "message": "服务状态",
  "data": {}
}
```

约束如下：

- stdout 只输出一份完整 JSON；stderr 承载日志。
- `schema` 不匹配时客户端必须拒绝解析，不能猜测字段。
- `code` 是稳定机器语义，`message` 是用户可读中文说明。
- 敏感读取命令只能由 Root 客户端调用，普通列表只返回安全摘要。
- 写操作使用稳定退出码，并保证 JSON 中 `ok` 与进程退出状态一致。

### 模块 HTTP 与 SSE

- `config/netproxy.json` 的 `api` 对象保存 listen、secret 和 allow_origins（Unix 权限 0600，Windows 系统私有目录）。默认 HTTP 127.0.0.1:9090，默认密钥 `NETPROXY`，默认允许任意来源，监听与跨域配置独立于密钥；0.0.0.0 显式开放私网 IPv4。校验实际 Host 和来源规则；允许单通配符，显式空密钥关闭 Bearer 校验，禁止 URL 凭据。禁止凭据进入日志、诊断或遥测。HTTP 不认证服务端，不能抵御端口冒用或窃听。
- 公开接口以 [OpenAPI 3.1](docs/public/openapi.json) 为准。JSON 响应固定返回 `schema=1`、`ok`、`code`、`message`、`data`，二进制下载和 SSE 独立编码。配置保存校验 revision。客户端断线不取消已接受写入；服务关闭停止准入，并等待有界事务收尾。上传与下载仅使用服务端私有临时文件或内容接口，不接受设备路径。SSE 只在有订阅者时共享核心流，先发完整快照；旧核心启动身份的帧必须丢弃，慢客户端不得无限缓存。
- HTTP 的 `HEAD` 不进入领域函数或 SSE。节点添加、编辑与导入直接传内容，复用领域事务，不落临时输入文件。SSE 文件事件按相关主题合并刷新，溢出必须重新校准快照；监听失效必须断开，不能保持连接却静默漏报。
- HTTP 请求体统一上限 4 MiB，超限返回 `api.body_too_large` 与 413；API 监听失败或意外退出按 1–30 秒退避恢复，不需要重启核心。
- 事件流的服务状态缓存每次发送仍核对当前文件身份与修改时间，不能只信内存 epoch；核心流按启动身份隔离。groups 更新在固定 40ms 窗口合并，实际模式消费原生 SubscribeClashMode，不能从节点分组猜测或遗漏模式变化。
- `traffic_statistics` 默认开启，仅由宿主配置决定，事务提交后在锁内同步到统计服务，不重载核心。请求与流量统计共用一条原生 `SubscribeConnections`。有连接订阅者或已开启记录时才建立，核对 PID、启动时间与状态文件；后端独立于界面生命周期。初始存量只作基线，按增量和关闭帧补差，按分钟批量写入。清空统计保留活动连接基线。连接明细仅显式订阅时发送，不能作为遥测或日志字段。
- 仪表盘内网 IPv4 统一读取 Go 在 `GET /api/v1/info` 返回的 `device_ipv4`。优先显示宿主默认网络接口的单播 IPv4，不要求属于私网地址段；其他接口仅回退到私网或链路本地地址。客户端不枚举网卡或根据连接地址推断。
- 核心内存百分比由 Go 按 sing-box 已用内存与设备总内存计算，设备总内存只读取一次。服务状态与实时流量快照均只对外提供百分比，缺少采样时返回 null。
- 模块只提供标准 HTTP + Bearer 接口，不向客户端交付凭据或拉起管理器。三端原生管理器默认连接本机地址，显式重连使用输入的地址和密钥请求 `GET /api/v1/info`，确认成功后保存到客户端用户配置。普通请求失败或 401 不修改保存的连接配置，不重发已接受的写入。
- 订阅创建、编辑和下载前共用领域设置校验，非法代理模式不得落盘后静默按直连执行，HTTP 不重复实现周期和代理模式规则。
- 请求正文读取期限由 HTTP Server 管理，不在 handler 中为无正文 GET 设置连接读期限，否则长查询与 SSE 会在 15 秒被标准库取消；SSE 保留心跳、逐帧写入期限与真实断连错误。

### 核心接口

- Service API 与 Clash API 的监听地址和密钥分别由 `config/singbox/config.json` 的 `services` 与 `experimental.clash_api` 定义。守护进程从运行配置解析 Service API，重载时仅在确认新核心身份后切换端点。

当前控制入口是稳定产品契约：

| 接口 | 本机客户端地址 | 用途 |
|---|---|---|
| Service API | `127.0.0.1:9091` | 核心状态、流量、节点组、选择和测速 |
| Clash API | `127.0.0.1:9092` | 第三方 Clash 客户端 |

静态配置默认只监听 `127.0.0.1`，本机客户端统一通过 loopback 访问；配置文件使用固定密钥 `singbox`。需要 LAN 控制时必须显式修改监听范围并同步评估鉴权和网络安全影响，不能只改一端。

## 客户端边界

**共享管理器**：Android、Windows、Linux 与 Web 的界面和业务逻辑按 `core/`、`feature/`、`navigation/` 组织。每个功能域拥有自己的 Repository、ViewModel 和 UI state；应用级长生命周期依赖由 `AppContainer` 组合。后台业务只从 `NetProxyApiClient` 发出，页面不读取后台路径或执行 Shell。一级入口为「仪表盘 / 代理 / 资源 / 设置」。代理页通过 `/policy-groups` 读取与操作原生策略组；资源页管理 Catalog。

各平台的节点和订阅在服务停止时仍可浏览；延迟、流量和当前选择等运行状态在服务 ready 后合并。

## Android 管理器

- 数据流保持 `Compose -> ViewModel -> Repository -> NetProxyApiClient -> 模块 HTTP API`。管理器不申请 Root，不执行 CLI，不直接读取 `/data/adb`、Catalog 文件或 PID。应用标签、图标与多用户由 Go 按需运行模块内 Java DEX 查询系统框架。
- ViewModel 按功能域持有不可变 `StateFlow`；Repository 负责命令组合和响应映射。不要重新堆回全能 Repository、全能 ViewModel 或静态 Service Locator。
- 构造依赖由 `AppContainer` 和 `NetProxyViewModelFactory` 提供，不引入 Hilt/Koin，除非先完成明确的全项目架构决策。
- `core/editor` 共用文本引擎和渲染，输入按平台适配，`feature/kernel/editor` 负责配置补全、校验和交互。保留 NOTICE 中的改编记录与 APK 内的 Apache-2.0 许可证。

### 连接与请求

- 普通 HTTP 读取、下载与图标查询随客户端取消；已接受写入有界收尾，不盲目重发。共享 SSE 在前台会话内只增加主题，最后消费者退出后保留 2 秒切页宽限，真正停止后清空会话；断线或切换连接配置后重新等待完整快照，不使用轮询回退。
- 管理器网络取消只取消本次 OkHttp Call，响应关闭后不得操作其他请求借用的池连接；普通连接池空闲期限短于服务端，只有普通 GET 的响应前通信故障可恢复一次，且共享原调用总时限，正文、超时、取消及 协议失败不重试，写操作不自动重发。SSE 使用独立调度器、独立 Call 与有界事件缓冲，不占普通请求配额。类型化响应直接解码 Envelope，事件帧只缓存自身的解码结果；筛选事件按帧引用去重，不能为每个 traffic 帧重解完整 groups 或深比较 JSON 树。

- 订阅页列表与 SSE 的 `subscriptions` 快照包含本地和 URL 订阅分组，普通详情同样可读本地分组；URL 私有设置与订阅修改仍限制为 URL 订阅。

### 应用清单与图标

- 三端共用 `GET /api/v1/apps` 与 `GET /api/v1/apps/icons/{key}`，按应用标识匹配，显示名与图标不参与规则。Android 按用户返回包名；桌面按进程名去重，清单只保留当前有效的图标键到本地资源的映射，不公开路径、不执行目标程序。
- Windows 优先读取运行中程序，再补充注册的应用，从本机 EXE 按需提取图标。Linux 合并进程与系统桌面入口，读取系统共享目录下的 PNG，可选用系统 `gdk-pixbuf-thumbnailer` 转换 SVG、XPM 等；缺失资源或解码器时使用占位图。
- 框架 DEX 绘制应用原生图标直接读取 Android 资源；`loadIcon()` 的厂商主题扩展会在独立 `app_process` 读取系统 Provider 时被拒绝，造成整批图标消失。未声明图标时返回空 `icon_key`，由管理器显示占位图；不得调用 `getDefaultActivityIcon()`，其厂商扩展同样可能使辅助进程原生崩溃。
- 应用清单通过一次 DEX 查询全部用户并准备固定 128px 的版本化 PNG，图标以 `icon_key` 经鉴权 HTTP 单独读取；滚动与显示密度变化不得重新启动 DEX 或传输 Base64。独立 `app_process` 的 `systemMain` 不执行应用绑定阶段的字体初始化，必须在创建绘图线程池前加载缺失的系统字体映射，并将其中的 `sans-serif` 交给框架 `setDefault` 解析和注册。延迟字体的 `native_instance` 可合法为 0，不得读取该字段判断初始化成功，也不能只依赖公开 `Typeface.DEFAULT`；否则可能误判加载失败或使符号图标触发原生断言并终止整份查询。缓存位于 `cache/android-icons` 的平目录，不进入诊断包；Worker 应用清单查询串行，全部用户成功完成后再统一清理，不能按一个用户的名单删除其他用户的图标。刷新清单不得清空正在显示的图标，仅在新资源就绪后替换。

### 界面与导航

- 遵循现有 miuix 视觉和交互：二级页使用 `AdaptiveTopAppBar`，分组标题使用 miuix `SmallTitle`，列表保持 Lazy item 粒度，卡片优先复用 `groupedCardItems`。有 miuix 对应组件时不另造 Material 风格替代品。
- 分应用搜索使用官方 GlassSearchOverlay 与官方顶栏过渡，不维护展开/收起动画状态机。代理模式只在普通页面展示；普通列表与搜索结果分别持有滚动状态，只展示与当前查询一致的结果。退出搜索清空查询，不改应用代理名单或保存配置。
- 应用代理模式保持在普通页面固定顶部区域，不作为应用列表条目滚动；搜索由顶栏按钮打开。应用图标失效只触发后台重新加载，不清空已展示图标，缓存命中须直接用于首帧。
- Miuix Nav 是页面导航状态唯一所有者。主分页动画必须从真实当前页开始，禁止通过临时目标页制造过渡。
- 两端由 `NetProxyApp` 注册统一路由，`ManagerHomePager` 和 `ManagerWindowLayout` 按窗口宽度呈现底栏或侧栏；主题偏好不改变其结构或布局形态。
- 模块 HTTP 可连接性与凭据有效性由应用入口统一检查；未确认可用时不启动模块页面读取，仅保留仪表盘与设置导航。动态分页按目的地身份恢复，不沿用旧页码。受限页面保留标题和返回键，读取失败与真实空内容必须区分，并在 Scaffold 实际内容区居中展示；权限变化不得取消已开始的写事务或丢弃编辑草稿。
- 管理器使用共享 Compose 资源自动匹配中文、英语、俄语和巴西葡萄牙语，英文是默认资源；界面文案放入字符串资源，不自行保存或强制覆盖系统语言。补全与校验逻辑不得依据翻译后的文本判断类型或错误分类。

### 草稿与保存

- `auto_start` 只影响下次开机，单独修改不得重载运行实例。分应用有效策略变化通过配置事务自动 reload，停止时只保存；管理器分应用、入站原生参数与网络匹配只在离页或进入后台合并提交，不使用闲置计时器或待保存提示。普通返回立即导航，提交时先登记目标与本次草稿快照，再由应用级短生命周期任务完成，不随页面销毁取消；重新读取只等待同配置文件的在途写入，不扫描整个作用域。写入阶段不得读取配置，写后确认须在解除该等待后执行；已确认的后端切换与重启同样完成收尾，未确认切换不得在离页后自动执行。保存失败须在页面退出后仍通知用户，页面存续时保留草稿；冲突只能显式放弃草稿后重新加载，恢复前台不得刷新覆盖草稿或借用新 revision 重试。开机自启、后端切换、节点与模式选择仍立即执行；切换后端、重启或进入入站子页前先提交已确认参数。搜索勾选只更新统一名单，不切换加载分支或重新计算搜索结果；默认与搜索列表共用选中优先和反序的显示排序，搜索重排不跟随已选条目滚动。Auto 节点选择只发布完整确认快照，不用缺少实际节点的占位状态覆盖已有显示。

### 路由与 DNS

- Tailscale 仅在主配置中成套管理端点、DNS 和 `preferred_by` 规则，不接管用户自定义端点。登录状态保存在 `data/singbox/tailscale`，会话和设备信息来自内核 Service API。认证密钥仅在重载事务中临时写入运行配置，不写入主配置或快照，不通过管理接口回读。eBPF 仅在运行时为本机组网目标补充绕过例外，不写回入站配置或更改共享网络策略。
- 路由表单只读写 singbox/config.json：单条件规则写入 route.rules，可选同步纯域名条件到 dns.rules。两个数组共享一次 revision 检查和配置事务。列表分组不改变执行顺序，打开编辑弹窗时核对 revision；冲突后不复用旧位置或自动重试。
- 默认插入位置在全局模式和 DNS 接管之后、内置站点分流之前。无法推断时由用户选择路由插入位置。保留多条件、logical、invert 和其他原生字段，不维护规则数据库。
- 默认 DNS 在查询前按域名选服务器，不做响应预查询。与 Route 共享域名优先级；IP、应用、端口和含 IP 的混合规则集只进入 Route，不能用 ENABLE_DEPRECATED_* 绕过核心检查。

## Windows 宿主

- MSI 通过 SCM 注册自动启动的 NetProxy 服务，以 LocalSystem 运行。私有数据目录由系统账户创建，无需向管理器授予读取权限。服务更新、移除与停止交给 SCM，GUI 不提权。
- Windows 与 Linux 共用桌面入口，关闭即退出管理器，窗口关闭不停止后台。管理 API 与 Android 共用配置和访问策略。除覆盖升级交接外，宿主启动读取 `auto_start` 决定是否启动内核。
- 进程身份和事件状态来自受管子进程而非系统扫描；宿主正常退出时先请求核心停止，异常退出由 Job Object 托底。

## Linux 宿主

- 桌面入口与 Windows 共用。systemd 以独立账户运行宿主，使用 CAP_NET_ADMIN、CAP_NET_RAW 和 CAP_BPF。宿主响应 SIGTERM 时等待请求退出并停止内核；保留 systemd cgroup 归属，不执行 Android 启动或厂商网络逻辑。
- 持久目录和运行目录均为 0700，仅供服务使用。普通用户直接通过管理 API 连接，无需加入服务组。
- `platform.OS` 明确入站校验、管理接口与能力声明。Linux 默认 TUN 并强制 auto_redirect，可切换 eBPF。桌面端复用 Wi-Fi 策略，分应用路由使用原生 process_name 与 process_path，Android 仍使用包名和 UID。

## 构建与发布

- 带预发布后缀的版本仍校验模块身份，以 GitHub Pre-release 发布，不生成稳定更新清单，不发送正式通知，也不进入 KernelSU 正式分发。

- CI 与 Release 通过 `build-module.yml` 并行构建五部分：Go/Shell 验证与模块压缩、固定签名 APK 与框架辅助 DEX、Web 生产面板，以及独立的 Windows x64 MSI 和 Linux x64 DEB、RPM。打包校验辅助程序固定的公开证书指纹。前三项汇合为唯一模块包；发布阶段只下载和核对同次构建的 ZIP、MSI、DEB、RPM，缺一不可，不重新编译或打包。
- `verify.yml` 面向 Pull Request 与手动源码验证，只读取公开源码并按变更范围执行 Native、Android、Windows、Linux、Web 生产构建或文档检查；Linux 本地打包验证后即丢弃。验证任务不得读取签名、发布、Telegram 或统计 Secrets，不得上传或发布产物。只有 `main` 上的 `ci.yml` 和 tag 发布工作流可以构建签名管理器与模块包。
- CI 变更范围从同分支上次成功验证的提交计算，不能只比较本次 push：前一轮被取消或失败的改动仍须验证；基线不可用时执行全部检查。仅改测试、周更工具或文档不发布开发包；PR 按 Gradle 源码集验证：`commonMain` 覆盖全部客户端，`jvmCommonMain` 覆盖 Android 和桌面，`skikoMain` 覆盖桌面和 Web。平台专属代码单独验证，共用图标、许可等仍覆盖引用方。
- 模块构建和 PR 核心验证在一次 Go 全量测试中采集 HTTP 与 SSE 样本，并按 OpenAPI 校验；独立文档部署只运行契约所需的 Go 测试。
- 版本计数与更新日志所需的 checkout 保留完整提交历史；可使用 `blob:none` 或稀疏检出减少历史文件下载。
- Linux DEB/RPM、Windows MSI 与 Android ZIP 使用相同版本和提交数；桌面安装包不进入 KernelSU 分发或模块更新清单。`NetProxy_<版本>_<构建号>_android_arm64.zip` 必须包含本次构建的管理器 APK。APK 只在首次解压检查时必需，覆盖安装后清理，热切换校验不得要求它仍然存在。
- 已有 nightly 预发布原地更新：先上传全部安装包，成功后发布同一构建号的 `update.json`，再更新说明，最后清理旧模块包与桌面安装包。nightly 标签仅用作固定下载入口，不随构建移动；实际构建源码以发布说明中的提交链接为准，不使用 GitHub 自动生成的 Source code 压缩包。查询确认不存在才创建，不删除已有 Release；正式标签不受影响。
- 模块使用 ZIP 容器和 XZ 9 压缩，根目录唯一的 `module.prop` 必须使用 Store，供 KernelSU 索引读取；汇合任务以 Store 追加 APK 与 `bin/android-platform.dex`，以 Deflate 追加 `webroot/`，不重新压缩核心。
- Web 管理器统一构建自 `src/manager/web`。同次构建的模块包和 Pages 共用 `web-panel` 产物。主分支按源码与构建输入精确缓存，纯文档变更或手动部署在未命中时重新构建。PR 和正式发布不复用面板产物缓存。分发前校验 Wasm、资源和许可证，不分发调试 sourcemap；KernelSU 入口为 `webroot/index.html`，文档站使用独立静态入口 `/panel/`，不加载 VitePress 布局或广告脚本。两端均由浏览器直连设备 API，不增加代理后端，也不改模块鉴权配置。
- 主仓库发布前只在本地校验模块身份，不依赖 KernelSU 服务或令牌。`publish-kernelsu.yml` 通过 `workflow_run` 监听“发布（Release）”，仅在正式发布成功后自动分发。自动分发核对 tag 与发布提交；手动重试默认只验证。两者都下载已发布的 ZIP，不重新构建。分发失败独立通知，不改变主仓库发布结果。
- KernelSU 仅从公开 `NetProxy-Project/NetProxy-KernelSU` 分发不可变正式版本。只同步 `module.yaml`、`.github/kernelsu/` 展示元数据和同一 ZIP（命名为 `netproxy-<构建号>-<版本>.zip`），不镜像源码、nightly 或历史版本。已发布版本只验证不可变状态和摘要，不覆盖、删除或移动 tag。`DIST_REPO_TOKEN` 仅授权分发仓库 Contents 读写，Administration 只读可选，不与主仓库的 `RESOURCE_UPDATE_TOKEN` 混用。
- 正式发布或 Android 受影响时，CI 在管理器构建任务中使用同一次 Gradle 调用执行单元测试、Lint 与 Release 构建；正式发布另用 go.mod 锁定源码构建 Linux 宿主核心，运行 TargetCore 用例，不把宿主产物打入模块。普通 CI 仅需模块打包时仍构建当前管理器，不额外执行 Android 验证。资源维护复用纯验证模式，不构建 APK，也不需要签名密钥。固定签名由 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 四个 GitHub Secrets 注入；缺失时构建失败，不生成替代密钥。CI 版本名保留提交短哈希，仅用于区分构建。
- Release 只能从与 `VERSION` 和 `docs/changelog.md` 对应章节完全一致的 `v<版本号>` tag 启动；预检失败时不得开始签名构建或创建 Release。
- `update-resources.yml` 通过 `update-resources.mjs` 分批检查规则及 Actions，汇总内核、规则及 Go/npm/Gradle/Android 依赖更新到一个 PR。GitHub Actions 更新只报告、不由定时任务静默改写。
- Composite Action 的仓库 Variables 由调用工作流通过 inputs 显式传入；在 Action 清单中直接读取 `vars` 会导致 Runner 加载失败，尚未开始构建就退出。

## 安全边界

- Catalog 元数据、订阅 Header 和 Provider 权限必须限制为 Root 可读。
- LAN 控制、CORS、Private Network Access 和远程鉴权变更属于安全设计，必须单独评审。
- 配置保存遵循「候选文件 -> 完整检查 -> 原子替换 -> reload」；检查失败恢复磁盘和编辑器状态，不留下半应用配置。
