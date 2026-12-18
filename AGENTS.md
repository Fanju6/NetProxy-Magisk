# NetProxy Agent Guide

本文件规定仓库协作方式。按任务读取对应源码和下表中的契约，不要求每次通读架构文档。用户当前明确指令优先于 Skill 的默认流程，但不绕过安全、权限或平台约束。

## 授权与安全

- 除非用户在当前请求中明确授权，不执行 `git add`、`git commit`、`git commit --amend`、`git rebase`、`git push`、发布或创建 PR。授权只在提出它的那一轮请求内有效，不延续到后续轮次。
- 保留用户已有的未提交改动。不要用 `git reset --hard`、破坏性 checkout 或批量清理来整理工作区。
- 不提交订阅地址、节点凭据、UUID、密钥、HWID、自定义 Header、签名材料、设备日志或 `local.properties`。
- 日志、历史和诊断包必须复用统一脱敏逻辑；诊断包内需要脱敏的 JSON 损坏时省略原文并注明原因，不能泄露无法识别的名单或凭据。修复问题时使用匿名 fixture，不把用户提供的真实链接写入测试。
- 不手工修改 `src/module/bin/` 下的 `netproxyd`、`sing-box`，也不手工修改 WebUI 构建目录或工作流生成的版本号。更新二进制和资源时使用对应构建/更新流程并核对来源。
- 删除用户数据、付款、对外发布、不可逆操作及改变真实网络状态需明确授权。使用真机前区分只读检查与安装、启停、重载、改配置等有副作用的操作。

## 项目边界

- `src/module/`：Magisk、KernelSU 与 APatch 模块，包含生命周期脚本、`netproxyd`、sing-box 配置、资源和打包内容。
- `src/netproxyd/`：模块专用 Go 组件，负责节点转换、Provider、订阅、配置、eBPF 运行时、Service API 与唯一允许的后台 Worker。
- `src/webui/`：原生 TypeScript 终端式 WebUI，构建产物写入 `src/module/webroot/netproxy/`。
- `src/android/app/`：Android 管理器，使用 Compose、miuix-nav 和内置 Android 配置编辑器。
- `src/android/module-bridge/`：随模块打包的 Android DEX，由 `netproxyd` 按需调用，不打入管理器 APK。
- `docs/`：VitePress 用户文档；`tests/`：Shell 契约与运行时回归测试。

`src/module/` 与设备上的 `/data/adb/modules/netproxy/` 1:1 对应，改脚本即改部署布局。

透明代理入站可选择 eBPF 或 Root TUN + auto_redirect，每次只运行一个受管入站；Catalog 是节点与订阅的持久事实源。

## 按改动范围查阅

跨组件契约以 [ARCHITECTURE.md](ARCHITECTURE.md) 为准。涉及多层时沿实际调用链检查，新增长期约束更新对应章节；工作方式变更才修改本文件。

| 涉及改动 | 对应约束 |
|---|---|
| 命令、脚本、开机、安装 | [入口](ARCHITECTURE.md#命令入口与脚本布局)、[Shell](ARCHITECTURE.md#shell-约定)、[安装与热更新](ARCHITECTURE.md#安装与热更新) |
| Go、Worker、日志、统计 | [宿主](ARCHITECTURE.md#go-宿主)、[日志与诊断](ARCHITECTURE.md#日志与诊断) |
| HTTP、CLI、SSE、鉴权 | [管理接口](ARCHITECTURE.md#管理接口)、[安全边界](ARCHITECTURE.md#安全边界) |
| 资源、策略组、节点 | [Catalog 与 Provider](ARCHITECTURE.md#catalog-与-provider)、[订阅事务](ARCHITECTURE.md#订阅事务)、[选择状态](ARCHITECTURE.md#选择状态) |
| 配置、启停、回滚 | [事实源](ARCHITECTURE.md#事实源)、[配置组合](ARCHITECTURE.md#sing-box-配置组合)、[事务与锁](ARCHITECTURE.md#事务与锁)、[生命周期](ARCHITECTURE.md#服务生命周期) |
| 入站、应用、网络 | [入站与应用策略](ARCHITECTURE.md#入站与应用策略)、[出站模式与网络策略](ARCHITECTURE.md#出站模式与网络策略)、[路由与 DNS](ARCHITECTURE.md#路由与-dns) |
| Android、导航、编辑、图标 | [管理器契约](ARCHITECTURE.md#android-管理器)、[Android 分层](src/android/ARCHITECTURE.md) |
| 终端 WebUI | [WebUI](ARCHITECTURE.md#webui) |
| CI、签名、版本、打包 | [构建与发布](ARCHITECTURE.md#构建与发布)、[贡献指南](CONTRIBUTING.md) |

## 跨组件约束

- `netproxyd` 是模块唯一 Go 宿主，仅提供启动、`stop` 和 `check`；业务通过 HTTP API 调用。布局由 `internal/paths.Layout` 推导，临时工作区使用模块 `tmp/`，原子写入使用目标同目录，不能将事务或锁作为缓存清理。
- 机器接口固定使用 `schema=1` JSON。stdout 只能包含结果 JSON，日志与诊断写 stderr；字段、错误码或状态语义变化必须同步检查 Shell、Go、Android、WebUI 和测试。
- Android 与第三方客户端均通过 HTTP API 使用 Bearer，模块不交付凭据。默认监听回环，并按配置校验 Host、Origin 和 Bearer；LAN、CORS、Private Network Access 和远程鉴权变化须单独评审。
- 客户端区分持久配置和实时状态。SSE 按核心实例隔离，重连等完整快照。结果未知时核对，不自动重发写入。
- Go 负责候选校验、revision、原子写入、运行时确认与回滚。遵循既有锁顺序；恢复未完成保留 journal 和备份。服务停止时保存配置不启动核心。
- Android 沿用 Compose、miuix 与 Miuix Nav，复用现有组件；中英俄文案使用原生资源。终端 WebUI 的 Root 命令集中于 `src/webui/src/exec.ts`。

## 本地开发资料

- 本地技能、方案、报告、验证产物与独立缓存统一放入 Git 忽略的 `.agents/`，不再创建仓库根级 `.tmp/` 或 `.codex/`；技能保持 `.agents/skills/` 的发现路径，工具安装记录 `skills-lock.json` 保留工具规定的位置。
- `plans/` 保存待执行方案，`reports/` 保存结论，`runs/<日期>-<任务>-<标识>/` 保存日志、构建产物和证据；脚本使用独立运行目录，禁止多个任务覆盖同一套产物。历史资料只作证据，不取代本文件或当前源码。
- `cache/` 只存可重建缓存；`assets/` 保存原稿与参考资料，不得自动清理。归档源码副本、设备证据及无法确认用途的文件须保留，清理前逐项确认；签名材料和访问密钥不放入此目录。工具原生的 `build/`、`node_modules/` 等生成目录不迁移。

## 验证

改动后执行 `git diff --check`，按影响范围选择[本地验证](CONTRIBUTING.md#本地验证)。修复缺陷优先覆盖真实触发条件；修改协议或解析器补匿名 fixture/golden。更换内核验证转换、Provider 和 Service API。不能执行的检查说明原因及剩余风险。

Host CLI 测试同时用 `NETPROXY_MODULE_DIR` 与 `NETPROXY_DEV_ROOT` 隔离持久目录和瞬态状态，避免写入系统 `/dev/netproxy` 或共享其他测试的服务锁；未设置后者时设备状态目录仍固定为 `/dev/netproxy`。

Android Root、开机启动、模块命令、快捷设置磁贴、eBPF、热点、多用户与应用分身、跨分组切换和 Navigation 动画必须在真机验证。UI 改动检查窄屏、深色模式、加载/空/失败状态，并提供截图或录屏。

## Git 提交约束

- 一次提交只处理一个清晰主题。不要把格式化、依赖升级和无关重构混进缺陷修复——混合提交会让回滚被迫连带撤销无关改动。
- 提交信息使用 Conventional Commits：`<type>(<scope>): <中文主题>`。type 只用仓库在用的六个：`feat`、`fix`、`refactor`、`docs`、`ci`、`chore`。不要引入 `style`、`perf`、`test` 等本仓未使用的类型。
- scope 用英文小写，取组件或功能域，例如 `module`、`native`、`webui`、`android`、`sub`、`catalog`、`ebpf`、`agents`。跨多个组件时省略 scope，不要写成 `a,b` 列表。
- 主题用中文，描述行为变化，不加句号，整行不超过 72 字符。例：`feat(sub): 订阅名称留空时自动获取`、`fix(android): 修复自动更新周期选择器卡在 24 小时`。
- 涉及多个文件或层级、包含多个行为变化，或单一主题但改动量、运行时影响或回滚风险较大的提交，必须写 body；即使主题本身单一，也不能只留下标题。body 至少说明主要行为变化、影响范围和验证结果，必要时补充触发条件、实现取舍、迁移约束或已知影响。
- body 只写 diff 里看不出来的信息，不要逐文件复述改了什么；真正微小且标题已经完整表达意图的提交才可以省略 body。
- 改动 `schema=1` JSON 字段、错误码或状态语义时，body 必须列出需要同步的调用方（Shell / Go / Android / WebUI / tests）。
- 历史中的不规范主题不作为先例，不为统一格式重写历史。

## 代码注释约束

- 注释语言按语种统一：Shell、Kotlin、Go 与 WebUI 的 TypeScript 一律中文。协议名、字段名、命令名、类型名保持原文，不翻译。Go 现有注释中英混用，新增和触及的注释写中文，不做全量翻译式改写。
- 导出的 Go 标识符若需 godoc 注释，按 Go 惯例以标识符名开头，其余说明用中文。
- Shell 文件头沿用现有格式，四个字段齐全：文件、功能、用法、依赖。
- Shell 函数头沿用 `# 参数:` / `# 返回:`，并注明退出码含义。新增函数补齐两项；改签名时同步更新——签名与注释不一致比没有注释更容易误导。
- 日志、帮助文本默认中文，分段沿用 `#######################################` 风格。
- 注释说明代码本身难以表达的时序、隐含契约、故障根因和取舍，不重复代码，不保留旧实现、外部文档链接或版本沿革。不设注释比例。
- 若注释是某项约束的唯一记录，删改前先将其落实到测试或文档。

## 防回退条款

新增防回退条款写清已发生的故障现象，避免把一般风格偏好列为硬约束。

- 分应用策略按 `<user-id>:<package>` 保存并在 Go 中按用户查询 UID——把多个 Android 用户合并成包名或直接把包名交给 sing-box 会在应用分身场景下静默漏配。
- Service API 与 Clash API 使用主配置中 `services`、`experimental.clash_api` 的固定监听与密钥——改回运行时随机 bootstrap 会让 WebUI 连不上核心且无任何报错。
- Android 依赖由 `AppContainer` 与 `NetProxyViewModelFactory` 手工构造——引入 Hilt/Koin 需先有全项目架构决策。
- 默认代理组未选择节点时必须阻断，不能让用户误以为流量正在代理。
- CI 与 Release 管理器 APK 使用同一固定签名；轮换密钥或改回临时签名会导致后续 APK 无法覆盖已安装版本。应用不按安装来源或签名证书限制使用，也不显示来源警告。
- 订阅自定义请求头走 `--headers-file` 而非命令行参数——命令行对全系统可见（`/proc/<pid>/cmdline`），会泄露鉴权 token。
- 订阅请求的默认 User-Agent 是 `sing-box`——多数机场按 UA 白名单返回 `Subscription-Userinfo`，改成自定义 UA 会拿到 200 但没有流量信息。

## 版本与发布

- `src/module/module.prop` 中只有 `version=` 由人手动维护；`versionCode` 由 CI 按提交数写入，手改会在下次构建被覆盖。
- CI 打包的是 `src/module/` 的内容而非目录本身，模块 zip 根目录直接是 `module.prop`。新增顶层文件时确认它应当出现在模块根目录。
