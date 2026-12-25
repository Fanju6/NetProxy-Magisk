# 架构说明

Android、Windows、Linux 与 Web 管理器共用页面、业务逻辑和 API 客户端。本文说明共享代码与平台适配的边界，后台接口以 [OpenAPI](../../docs/public/openapi.json) 为准。

跨组件事实源、Catalog、Provider、sing-box 运行时与发布边界见仓库根目录的 [ARCHITECTURE.md](../../ARCHITECTURE.md)，自动化编码约束见 [AGENTS.md](../../AGENTS.md)。

## 设计目标

- 共享层负责业务交互、导航与状态呈现。各平台入口只组合依赖及适配系统能力。
- 更新通道保存在本地，`/updates/latest` 默认查询正式版，`?channel=nightly` 查询测试版。只提示更高构建号的版本，切换通道不触发安装。仅原生客户端可在用户确认后下载本机安装包，独立从官方 GitHub Release 核对通道、版本、构建号、平台、大小和 SHA-256（测试版固定标签 `nightly`，文件名用实际版本），不使用宿主返回的 URL 或管理 API 凭据。桌面交给系统安装器，不增加远程安装 API。
- Windows 应用内更新通过 `runas` 启动系统 `msiexec.exe`。管理器不提权，授权取消时不退出。升级时仅由新 MSI 检查管理器占用，旧包的嵌套卸载跳过重复检查。
- Android 10 起，先通过 MediaStore 将已校验的模块 ZIP 发布到下载目录，再在前台交给 KernelSU、APatch（`ACTION_VIEW`）或 Magisk（`com.topjohnwu.magisk.intent.FLASH`）。安装器在自己的任务中打开，避免替换 APK 时随管理器一起关闭。只向指定接收方临时授予该文件的读取权限，多目标用系统选择器。跳转不代表安装成功，取消或无法跳转时仍可手动安装。
- 节点、订阅、服务与配置由所连接的 `netproxyd` 管理。
- 页面不直接读写 `/data/adb`，也不通过 PID 猜测服务状态。
- 所有后台业务通过 HTTP API，管理器不申请 Root、不执行 Shell。
- 功能域可以独立测试和演进，避免共享的全能 Repository 或 ViewModel。

## 分层

```text
Compose Screen
    ↓ event / StateFlow
ViewModel
    ↓ typed operation
Repository
    ↓ schema=1 JSON
NetProxyApiClient
    ↓ HTTP JSON / SSE
Go Worker HTTP API
```

### `core`

仪表盘、代理、资源、设置及其子页位于 `shared/src/commonMain`，各平台共用页面、ViewModel、API 客户端及 SSE 快照。JSON 编辑器也在共享层，包括画布、高亮、查找、补全、内置 Schema 加载、校验及配置保存。`jvmCommonMain` 复用 Android 与桌面端的 OkHttp、响应解码、节点文件读取与十进制校验。`skikoMain` 复用浏览器与桌面端的着色器、图标、组合输入、诊断下载及会话生命周期。Android 保留原生输入连接、文件导入和凭据存储；Web 使用 ComposeViewport、浏览器输入会话、文件选择和 Fetch。管理器通过 API 读取宿主的应用、图标和网卡候选，不枚举客户端网卡。受管 TUN 的表单、JSON 补全与校验共同使用宿主声明的 `tun_fields`。外观偏好共用 JSON 格式，存储介质按平台选择，诊断包通过同一脱敏 API 生成，下载及系统分享由平台处理。

主导航的目的地、Pager 行为、图标和页面由各平台共享，代理页面布局偏好分别持久化在 Android 应用存储、桌面用户偏好和浏览器本地存储。关于页共用着色器源码、颜色、动画、滚动淡出与链接文案；Android 用 RuntimeShader、Web 用 Skiko 绘制同一效果。

窗口适配基于界面缩放前的实际 dp：宽度至少 840 dp，或宽度至少 600 dp 且高宽比小于 1.2 时使用宽屏导航；达到 1200 dp 默认展开侧栏。宽屏主页面使用 MIUIX GlassNavigationRail，共用 760 dp 内容宽度上限；顶部胶囊与应用栏共用一行，展开侧栏后恢复页标题。宽屏玻璃侧栏浮在全窗口路由上方，只有各页的前景内容避让侧栏，背景和过渡贯穿窗口。普通子页打开时侧栏仍可用，但不高亮主页面。策略组、订阅、节点和 JSON 编辑器也复用这个布局。保存期间阻止侧栏切页；JSON 编辑器使用导航旁的全部工作宽度，通过侧栏离开时仍检查未保存改动。缩放窗口不重建 NavDisplay 返回栈。

`core` 只放跨功能域基础设施：

- `api`：连接配置、HTTP JSON、诊断包下载与共享 SSE。
- `config`：通过 NetProxyApiClient 读取、校验和保存带 revision 的配置，负责在途写入的应用级收尾。具体分区的模型与编解码留在功能域。
- `editor`：内置 JSON 编辑器的文本、选区、查找、语法高亮与编辑交互。
- `di`：应用组合根与 ViewModel 构造注入。
- `module`：模块安装环境和服务公共模型。
- `ui`：不包含业务状态的共享 Compose 组件和主题。

`core/di` 是组合根，可创建各 feature 的依赖；其余 `core` 不依赖具体 feature。新增模块能力时，应先判断它属于某个业务域还是确实会被多个业务域复用。

### `feature`

每个功能域按需要包含：

```text
feature/<name>/
├── data/          # Repository 与平台数据源
├── model/         # 领域模型
└── presentation/  # Screen、ViewModel 与纯展示状态
```

不是每个目录都必须存在。只被一个页面使用的小型展示组件可以与 Screen 同文件；拥有独立状态、生命周期或复用价值时再拆分。

## 状态所有权

- 代理页通过 `/policy-groups?source=config` 读取持久成员，通过运行态快照与 `groups` 事件确认当前核心信息。运行帧只提供状态，`config_revision` 变化时重读配置；停服帧已含对应修订的持久成员，可以直接复用。手动刷新、写后核对与运行转停服确认独立保留。仅在非实时快照明确返回 `can_select_offline=true` 时，允许查看和修改 Selector 默认选择；过渡态、校准中及缺少该字段时只读。测速必须有实时核心。策略组编辑使用同一份原生 `config.json`。
- 资源页管理本地节点、文件导入和 URL 订阅，不保存代理选择。仪表盘只提供代理页入口，不再推断单一活动节点。

- `feature/inbound` 管理入站后端、独立 `root_policy` 三态和原生 eBPF/TUN 表单，复用 `ConfigRepository` 的 HTTP 内容提交与分区 revision。唯一事实源为 `config/singbox/inbound.json`，表单更新只替换所拥有的原生字段并保留其余字段；冲突必须重新加载。Root 选择即时提交自己的分区，复用后端标量保存流程并先提交已确认原生草稿；不在应用列表创建 Root 条目，也不扩展应用名单格式。完整 JSON 编辑位于入站页右上角菜单。
- `SettingsViewModel` 管理设置交互；`SettingsConfig` 通过 `ConfigRepository` 读写 `netproxy/wifi`、`netproxy/auto_start`、`netproxy/api`，各自持有独立 revision，只提交所拥有的分区，不读后合并整份旧快照。两个保存任务独立维护在途状态，写入阶段不重新读取配置。入站页只依赖 `InboundViewModel`，分应用入口位于入站页。分应用通过 `ConfigRepository` 保存带 revision 的 `inbound/app` 分区，Go 负责应用与回滚；`AppsViewModel` 合并全部模式、开关与名单编辑，仅在离页或进入后台提交，不设闲置计时器。应用代理和规则选包共用 `/apps` 清单，在快照变化时排序，按可见项加载图标。应用代理保留 Android 用户标识或已退出的桌面进程；规则选包按包名去重，优先展示主用户条目。应用条目不保存勾选状态，统一读取当前名单；搜索匹配结果与勾选独立，只有关键词、过滤条件和应用清单变化时重新计算。默认列表与搜索列表复用选中优先和反序的显示排序，勾选只更新名单与排序投影；搜索重排保持视口位置，不跟随已选条目上移。搜索使用官方 GlassSearchOverlay，模式设置不进入搜索浮层；普通列表与搜索列表分别持有滚动状态，模型筛选沿用查询代际隔离。
- 模块 JSON 分区读取允许字段省略，沿用类型模型的构造默认值；写入始终包含默认字段，不能把全默认分区编码为 `{}`。模块内容复用现有 kotlinx.serialization 并单独拒绝未知字段；布尔字段在类型解码前检查 JSON primitive 类型，避免引号布尔值被宽容解码，不改变模块 API 响应的未知字段兼容策略。
- 应用代理默认关闭，读取时以持久配置为准；模式选择在顶栏菜单内，搜索由顶栏按钮打开官方 GlassSearchOverlay，搜索层不复制模式设置。刷新图标缓存不重建条目的图标状态，新图加载成功才替换已展示图，重新进入列表时直接使用图标键匹配的缓存。
- 网络匹配在顶栏菜单独立设置启停、黑/白名单模式和非 Wi-Fi 策略；关闭只修改开关，仍可编辑两份独立的 SSID 名单。添加弹窗通过 ConfigRepository 查询只读 `network wifi-list` 候选，按名称忽略大小写筛选；手动输入须单独勾选，查询失败时仍可添加。确认只修改页面草稿，保存名称时精确保留原文。列表只显示当前模式的名单，不因网络变化刷新。候选不进入遥测，页面不读取系统 Wi-Fi 文件或执行额外 Root 命令。
- 入站原生参数和网络匹配同样合并已确认的页面草稿，离页或进入后台时提交；未确认弹窗不进入草稿。普通返回先登记提交快照，立即导航，不展示待保存提示。`AppContainer` 持有应用级 `ConfigurationWrites`，只管理任务生命周期、按配置文件等待写入和失败通知；不管理草稿类型或配置事务。任务不随页面 ViewModel 销毁取消，`ConfigRepository` 只等待目标文件的在途写入，写后确认在解除等待后读取配置。草稿比较、revision 和事务结果仍归各功能域，没有磁盘草稿或后台保存服务。写入期间的新编辑和撤销继续保留，旧结果只推进确认基线与 revision；提交触发后的新编辑须等下次触发，不自动追随排队或在途保存。页面存续时失败保留草稿，重新加载须显式放弃，不借用新 revision 重试。后端切换、重启和进入入站子页仍先等待参数提交；已确认切换与重启由应用级任务完成收尾，未确认切换不在离页后执行。开机自启、节点、模式和主题保持即时操作，显式保存的编辑器不受影响。
- `feature/routing` 使用 ConfigRepository 读写完整 singbox/config.json，从同一快照获取策略组、route.rules 和 dns.rules。列表按原生路由索引定位，域名规则可联动唯一匹配的简单 DNS 规则。高级规则保留原顺序并使用 JSON 编辑器。保存失败保留草稿，revision 变化时要求重新加载。
- 后端切换在服务运行时需要确认；只有配置与实际服务后端均确认后才显示成功。`active_backend` 保留内部校验，不作为常驻设置项展示，为 null 时不从配置推测。首次配置与选项读取完成后一次展示表单，刷新保留旧表单和正常颜色；保存取消在途刷新，避免旧结果覆盖新 revision，写入仍串行并检查冲突。完整入站 JSON 编辑位于入站页，包装 Schema 引用内置 sing-box 原生定义。
- 入站列表输入每行一个值，候选勾选直接操作列表，不按逗号拆分原生标签或接口名。保存失败保留候选与原 revision 供用户核对；后续刷新失败时实际状态未知，不沿用旧 ready 快照或自动重试。
- 入站保存不弹出整页加载框或改变表单颜色；耗时操作仅在对应项显示局部进度。编辑弹窗固定筛选方式、输入区和按钮，只有候选列表独立滚动，长输入在输入框内滚动。
- 核心只加载 Go 装配的 `runtime/config.json`；该运行时文档只读，保留用户入站并追加一个受管入站。

- ViewModel 持有页面状态，并通过不可变 `StateFlow` 暴露。
- Repository 负责命令组合与模块响应映射，不保存 Compose 状态。
- `AppContainer` 只在应用入口创建长期依赖，不提供运行时服务定位。
- Miuix Nav 条目拥有自己的 ViewModelStore；列表、详情和编辑页面使用独立 ViewModel。
- `NetProxyApp` 统一声明三端的主题、导航、连接状态与保存失败通知。`ManagerHomePager` 负责主分页和底栏，宽屏由 `ManagerWindowLayout` 承载同一导航栈。仪表盘状态只在仪表盘收集。
- `HostAccessViewModel` 在应用入口检查模块 HTTP 可连接性与凭据有效性，启动与恢复前台共用同一状态，检查在途时不清空上次结果。未确认可用时主导航只保留仪表盘和设置，主题与关于可独立使用；模块路由由 `HostPage` 统一阻止无效读取，并保存编辑器的可恢复状态。分页保存目的地身份，不保存会随权限变化失效的索引。
- 首次读取失败使用 `ContentStatus` 在 Scaffold 内容区居中展示，不作为空列表或默认配置；后续读取失败保留已加载内容和草稿。日志按服务/核心分别持有加载与错误状态，不让另一页成功读取清除本页失败。
- 仪表盘快照合并放在纯 Kotlin reducer 中，处理器占用只用同一核心的两次有效计数计算。三端直接显示模块返回的核心内存百分比，缺少采样不显示数值。三端统一使用连接握手返回的内网地址，不额外轮询或从 API URL 推断。

## HTTP 契约

三端都按完整 JSON 信封解码：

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

- JSON 响应与 HTTP 状态同时检查，沿用模块 API 的 `schema=1`、错误码和持久化语义。
- `schema` 不匹配时拒绝解析，避免静默误读新旧接口。
- 命令失败统一转换为 `ModuleApiException`，保留稳定错误码。
- 文件导入与配置保存直接提交内容。JVM 诊断下载先写同目录临时文件，流式校验 64 MiB 上限和长度后再原子替换目标，失败或取消保留原文件。
- 读取、图标查询与下载只取消对应的 OkHttp Call；普通 GET 在响应前的通信故障最多恢复一次，沿用原 Call 总时限，正文、取消、超时与 协议失败不重试。已接受写入使用有界独立收尾，不因页面离开取消，也不自动重发。一个共享 SSE 使用独立调度器，不占普通请求配额；前台会话只增加主题，消费者切页保留 2 秒宽限，真正停止后清空会话，重连等待完整快照。类型化响应直接解码 Envelope，事件帧缓存自身结果，以引用去重，不深比较 JSON 树。
- 诊断包保存后删除临时副本；分享副本保留一天，在下次导出时清理过期文件，避免外部应用读取前被删除。
- UI 不直接解析 `config/netproxy.json`、Catalog 文件、日志文本或进程列表来推断业务结果。

## 安全边界

- 应用数据禁止系统云备份。
- FileProvider 只共享 `cache/reports/` 下的诊断包。
- Android 和桌面端只连接数字回环 HTTP 地址，禁用代理。Web 连接用户指定的 HTTP(S) 地址，浏览器只保存验证通过的地址，密钥仅在页面会话内存中保存。两端均禁止重定向。
- Web 切换设备先校验新连接，再替换传输对象、事件订阅及页面状态。前台恢复不抢占用户重连。跨设备的 HTTP 连接没有传输加密，仅用于可信网络。
- Android 和桌面端复用 `LocalHostEnvironment` 探测与重连。首次使用默认地址和密钥，用户输入的地址和密钥仅在 `GET /api/v1/info` 验证通过后保存。Android 使用应用私有、不可备份的目录，桌面端使用当前用户偏好设置；明文 HTTP 不验证服务端身份。
- API 连接和服务配置分离。客户端连接弹窗不修改服务器；服务端底部面板按 `netproxy/api` 的 revision 提交配置，保留未编辑字段。保存成功后只验证新连接，不重发配置。远端关闭局域网访问时不会改连当前浏览器的回环地址。
- `src/netproxyd/android-platform/` 只依赖 Android 框架，复用此工程的 `:android-platform:assembleDex` 构建任务。产物 `bin/android-platform.dex` 随模块打包，由 Go 按需启动，不属于管理器 APK，也不是常驻服务。
- Android 快捷磁贴与界面共用服务仓库和 API 连接。仅唤起磁贴时不创建界面工厂、日志仓库、主题偏好与测速记录。
- 设置中的「网络活动」由共享层 `feature/activity` 实现。请求页仅可见时订阅 `connections`，在本地按状态、搜索词和排序方式展示，不自行持久化。统计页在右上角菜单中单选开启或关闭统计，通过 `ConfigRepository` 保存 `netproxy/traffic_statistics` 分区；通过 `/traffic/usage` 按服务端本地日期查询，只有当前周期且开启记录时才定时刷新。四端都不直接访问内核控制接口。
- 应用代理和搜索共用应用清单及可见项图标加载。Android 按用户和包名匹配，桌面按进程名匹配并补回已保存但未运行的项。桌面图标由宿主按需提取；Android 一次 DEX 查询全部用户并准备固定 128px 的 PNG；图标键包含用户、应用版本与资源配置。Android 应用查询串行，完成全部用户后统一清理缓存。滚动只请求可见项缺少的 PNG，显示尺寸变化只缩放，管理器有界并发解码并复用内存图片；刷新清单不清空已显示图标。
- 日志与诊断包的敏感信息脱敏由模块统一完成，Android 端不重复实现另一套规则。
- 发布签名、订阅地址、节点凭据和设备日志不得进入仓库。

## 测试策略

- `NetProxyApiClientTest` 固定 HTTP JSON 与错误语义。
- reducer、解析器、配置转换和 schema 补全使用 JVM 单元测试。
- 模块 API 连接、文件分享、快捷设置磁贴和多用户应用枚举使用真机验证。
- 每次提交至少运行：

```bash
./gradlew :android:testDebugUnitTest :shared:testAndroidHostTest :web:compileKotlinWasmJs :shared:desktopTest :desktop:compileKotlinDesktop :android:lintDebug :android:assembleDebug
```

发布前额外运行 `:android:assembleRelease :android-platform:assembleDex :web:wasmJsBrowserDistribution`。

## 扩展原则

1. 新命令先在模块定义稳定 JSON 契约，再增加 Android Repository 方法。
2. ViewModel 通过构造参数接收依赖，不读取 Application 单例。
3. 业务判断优先写成纯函数并覆盖测试。
4. 页面文件按职责拆分，不以行数作为唯一标准。
5. 界面文案位于 `shared/src/commonMain/composeResources`，三端自动匹配英语、中文、俄语和巴西葡萄牙语，Android 原生资源只保留系统入口需要的应用名；未支持的语言使用英文，不增加应用内语言状态。
6. 不为尚未出现的需求预建抽象层，出现真实重复后再提取。
