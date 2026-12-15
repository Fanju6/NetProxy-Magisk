# 架构说明

本文说明 NetProxy Android Manager 的代码边界、数据流和扩展原则。它不是模块实现文档；模块侧命令与 JSON 字段以兼容版本的 `netproxyctl` 契约为准。

跨组件事实源、Catalog、Provider、sing-box 运行时与发布边界见仓库根目录的 [ARCHITECTURE.md](../../ARCHITECTURE.md)，自动化编码约束见 [AGENTS.md](../../AGENTS.md)。

## 设计目标

- Android 端只负责交互、Android 平台能力和状态呈现。
- 节点、订阅、服务与配置的事实源位于 NetProxy 模块。
- 页面不直接读写 `/data/adb`，也不通过 PID 猜测服务状态。
- 所有模块业务通过本机 HTTPS API，管理器不申请 Root、不执行 CLI。
- 功能域可以独立测试和演进，避免共享的全能 Repository 或 ViewModel。

## 分层

```text
Compose Screen
    ↓ event / StateFlow
ViewModel
    ↓ typed operation
Repository
    ↓ schema=1 JSON
ModuleApiClient
    ↓ pinned HTTPS JSON / SSE
Go Worker HTTP API
```

### `core`

`core` 只放跨功能域基础设施：

- `api`：证书钉扎、凭据私有交付、HTTP JSON、诊断包下载与共享 SSE。
- `config`：通过 ModuleApiClient 读取、校验和保存带 revision 的配置，负责在途写入的应用级收尾。具体分区的模型与编解码留在功能域。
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

- `feature/inbound` 管理入站后端、独立 `root_policy` 三态和原生 eBPF/TUN 表单，复用 `ConfigRepository` 的 HTTP 内容提交与分区 revision。唯一事实源为 `config/inbound/inbound.json`，表单更新只替换所拥有的原生字段并保留其余字段；冲突必须重新加载。Root 选择即时提交自己的分区，复用后端标量保存流程并先提交已确认原生草稿；不在应用列表创建 Root 条目，也不扩展应用名单格式。完整 JSON 编辑位于入站页右上角菜单。
- `SettingsViewModel` 管理模块开关与独立「网络匹配」页的 Wi-Fi 策略；通过 `ConfigRepository` 与 kotlinx.serialization 类型模型读取 `config/module.json` 的 `module/wifi`、`module/auto_start` 分区，各自持有独立 revision，只提交所拥有的分区，不读后合并整份旧快照。两个保存任务独立维护在途状态，写入阶段不重新读取配置。入站页只依赖 `InboundViewModel`，分应用入口位于入站页。分应用通过 `ConfigRepository` 保存带 revision 的 `inbound/app` 分区，Go 负责应用与回滚；`AppsViewModel` 合并全部模式、开关与名单编辑，仅在离页或进入后台提交，不设闲置计时器。应用条目不保存勾选状态，统一读取当前名单；搜索匹配结果与勾选独立，只有关键词、过滤条件和应用清单变化时重新计算。默认列表与搜索列表复用选中优先和反序的显示排序，勾选只更新名单与排序投影；搜索重排保持视口位置，不跟随已选条目上移。搜索使用官方 GlassSearchOverlay，模式设置不进入搜索浮层；普通列表与搜索列表分别持有滚动状态，模型筛选沿用查询代际隔离。
- 模块 JSON 分区读取允许字段省略，沿用类型模型的构造默认值；写入始终包含默认字段，不能把全默认分区编码为 `{}`。模块内容复用现有 kotlinx.serialization 并单独拒绝未知字段；布尔字段在类型解码前检查 JSON primitive 类型，避免引号布尔值被宽容解码，不改变 CLI 响应的未知字段兼容策略。
- 应用代理默认关闭，读取时以持久配置为准；模式选择保持在普通页面顶部，搜索由顶栏按钮打开官方 GlassSearchOverlay，搜索层不复制模式设置。刷新图标缓存不重建条目的图标状态，新图加载成功才替换已展示图，重新进入列表时直接使用图标键匹配的缓存。
- 网络匹配配置分别保存启用开关与黑/白名单模式，界面派生为关闭/黑名单/白名单三态；关闭只修改开关，保留原模式与两份 SSID JSON 名单。名称精确保留。添加弹窗通过 ConfigRepository 查询只读 `network wifi-list` 候选，查询失败仍允许手动输入；确认只修改页面草稿，取消和未确认输入不保存。列表只显示当前名单，不因网络变化刷新。候选不进入遥测，页面不读取系统 Wi-Fi 文件或执行额外 Root 命令。
- 入站原生参数和网络匹配同样合并已确认的页面草稿，离页或进入后台时提交；未确认弹窗不进入草稿。普通返回先登记提交快照，立即导航，不展示待保存提示。`AppContainer` 持有应用级 `ConfigurationWrites`，只管理任务生命周期、按配置文件等待写入和失败通知；不管理草稿类型或配置事务。任务不随页面 ViewModel 销毁取消，`ConfigRepository` 只等待目标文件的在途写入，写后确认在解除等待后读取配置。草稿比较、revision 和事务结果仍归各功能域，没有磁盘草稿或后台保存服务。写入期间的新编辑和撤销继续保留，旧结果只推进确认基线与 revision；提交触发后的新编辑须等下次触发，不自动追随排队或在途保存。页面存续时失败保留草稿，重新加载须显式放弃，不借用新 revision 重试。后端切换、重启和进入入站子页仍先等待参数提交；已确认切换与重启由应用级任务完成收尾，未确认切换不在离页后执行。开机自启、节点、模式和主题保持即时操作，显式保存的编辑器不受影响。
- `feature/routing` 通过 `ConfigRepository` 编辑 proxy/direct/block 本地规则集，也可将简单规则指向原生策略组并保存到主配置的 `route` 分区。列表按规则所在文档和文件内索引定位，各文档独立保留 revision 与读取错误。表单保留其他原生规则及顺序；不适合表单的规则继续使用 JSON 编辑器。保存失败保留草稿，原 revision 已变化时要求显式重新加载。
- 后端切换在服务运行时需要确认；只有配置与实际服务后端均确认后才显示成功。`active_backend` 保留内部校验，不作为常驻设置项展示，为 null 时不从配置推测。首次配置与选项读取完成后一次展示表单，刷新保留旧表单和正常颜色；保存取消在途刷新，避免旧结果覆盖新 revision，写入仍串行并检查冲突。完整入站 JSON 编辑位于入站页，包装 Schema 引用内置 sing-box 原生定义。
- 入站列表输入每行一个值，候选勾选直接操作列表，不按逗号拆分原生标签或接口名。保存失败保留候选与原 revision 供用户核对；后续刷新失败时实际状态未知，不沿用旧 ready 快照或自动重试。
- 入站保存不弹出整页加载框或改变表单颜色；耗时操作仅在对应项显示局部进度。编辑弹窗固定筛选方式、输入区和按钮，只有候选列表独立滚动，长输入在输入框内滚动。
- 核心只加载 Go 装配的 `runtime/config.json`；该运行时文档只读，保留用户入站并追加一个受管入站。

- ViewModel 持有页面状态，并通过不可变 `StateFlow` 暴露。
- Repository 负责命令组合与模块响应映射，不保存 Compose 状态。
- `AppContainer` 只在应用入口创建长期依赖，不提供运行时服务定位。
- Miuix Nav 条目拥有自己的 ViewModelStore；列表、详情和编辑页面使用独立 ViewModel。
- `MainActivity` 组合主分页，`MainBottomBar` 是唯一底部导航实现；主题状态不参与导航结构选择。
- `ModuleAccessViewModel` 在应用入口检查模块 HTTPS 可连接性与服务身份，启动与恢复前台共用同一状态，检查在途时不清空上次结果。未确认可用时主导航只保留仪表盘和设置，主题与关于可独立使用；模块路由由 `ModulePage` 统一阻止无效读取，并保存编辑器的可恢复状态。分页保存目的地身份，不保存会随权限变化失效的索引。
- 首次读取失败使用 `ContentStatus` 在 Scaffold 内容区居中展示，不作为空列表或默认配置；后续读取失败保留已加载内容和草稿。日志按服务/核心分别持有加载与错误状态，不让另一页成功读取清除本页失败。
- 仪表盘快照合并放在纯 Kotlin reducer 中。内网地址在前台订阅及 Android 网络变化时独立读取，不随流量事件枚举网卡，退出前台时释放监听。

## HTTP 契约

Android 端只接受一份完整 JSON：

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

- JSON 响应与 HTTP 状态同时检查，沿用 CLI 的 `schema=1`、错误码和持久化语义。
- `schema` 不匹配时拒绝解析，避免静默误读新旧接口。
- 命令失败统一转换为 `ModuleApiException`，保留稳定错误码。
- 文件导入与配置保存直接提交内容。诊断下载只写应用私有临时文件，流式校验 64 MiB 上限和长度，失败或取消删除部分下载。
- 读取、图标查询与下载只取消对应的 OkHttp Call；普通 GET 在响应前的通信故障最多恢复一次，沿用原 Call 总时限，正文、取消、超时与 TLS 身份、握手或协议失败不重试。证书或对端身份验证异常及其包装清除对应凭据，普通 SSL 读写故障保留凭据。已接受写入使用有界独立收尾，不因页面离开取消，也不自动重发。一个共享 SSE 使用独立调度器，不占普通请求配额；前台会话只增加主题，消费者切页保留 2 秒宽限，真正停止后清空会话，重连等待完整快照。类型化响应直接解码 Envelope，事件帧缓存自身结果，以引用去重，不深比较 JSON 树。
- 诊断包保存后删除临时副本；分享副本保留一天，在下次导出时清理过期文件，避免外部应用读取前被删除。
- UI 不直接解析 `config/module.json`、Catalog 文件、日志文本或进程列表来推断业务结果。

## 安全边界

- 应用数据禁止系统云备份。
- FileProvider 只共享 `cache/reports/` 下的诊断包。
- Bearer 只发送到已钉扎的 loopback HTTPS 服务，禁用代理与重定向。
- 安装证书作为固定本机身份，以指纹和主机名验证，不以设备时钟或证书日期决定身份是否可信。
- 非导出 `ConnectionProvider` 只接受 Binder UID 0 的交付；模块 Java 辅助程序先验证官方签名、用户 0 和实际 Provider 身份。HTTP 引导只触发交付，不返回凭据。
- `platform` 子项目只依赖 Android 框架，DEX 由 Go 按需启动，不是 Android 常驻服务。
- 应用清单一次 DEX 查询全部用户并准备固定 128px 的 PNG；图标键包含用户、应用版本与资源配置。模块应用查询串行，完成全部用户后统一清理缓存；私有凭据交付使用独立互斥，不等待应用查询。滚动只读取已缓存的 PNG，显示尺寸变化只缩放，管理器有界并发解码并复用内存图片；刷新清单不清空已显示图标。
- 日志与诊断包的敏感信息脱敏由模块统一完成，Android 端不重复实现另一套规则。
- 发布签名、订阅地址、节点凭据和设备日志不得进入仓库。

## 测试策略

- `ModuleApiClientTest` 固定 HTTP JSON 与错误语义。
- reducer、解析器、配置转换和 schema 补全使用 JVM 单元测试。
- 可信凭据交付、模块 API、文件分享、快捷设置磁贴和多用户应用枚举使用真机验证。
- 每次提交至少运行：

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

发布前额外运行 `assembleRelease`，确保 R8 和资源压缩可用。

## 扩展原则

1. 新命令先在模块定义稳定 JSON 契约，再增加 Android Repository 方法。
2. ViewModel 通过构造参数接收依赖，不读取 Application 单例。
3. 业务判断优先写成纯函数并覆盖测试。
4. 页面文件按职责拆分，不以行数作为唯一标准。
5. 界面文案使用完整的英文默认资源及中文、俄语资源，由 Android 自动匹配系统语言；未支持的语言使用英文，不增加应用内语言状态。
6. 不为尚未出现的需求预建抽象层，出现真实重复后再提取。
