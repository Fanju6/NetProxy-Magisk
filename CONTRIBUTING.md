# 参与贡献

感谢你为 NetProxy 提交改进。仓库包含共享管理器、Go 后台、默认配置、各平台安装包和文档站。先看[系统边界](ARCHITECTURE.md#系统边界)，将改动限制在对应目录，并说明是否改变跨组件契约。

目录见 [README](README.md) 的「源码结构」。协作与编码约定见 [AGENTS.md](AGENTS.md)；涉及跨组件行为时查阅[架构与契约](ARCHITECTURE.md)的对应章节，客户端内部分层见 [管理器架构](src/manager/ARCHITECTURE.md)。

修改 HTTP 或 SSE 时，同步更新 [OpenAPI](docs/public/openapi.json)、Go 实现和共享管理器调用方。仓库根目录运行 `npm ci --prefix docs` 后执行 `node docs/scripts/check-api.mjs --go`，核对路由、请求、响应和事件。

## sing-box 内核

Android arm64 的 netproxyd 与 sing-box 共用 [go.mod](src/netproxyd/go.mod) 指定的 Go 1.27.5 和 [资源清单](.github/resources.json) 的 `androidGo` 配置：NDK r30（30.0.16248370）、API 30、`CGO_ENABLED=1`。三端打包时由 `.github/scripts/build-core.mjs` 使用同一版本源码和 `singBox.buildTags` 构建，Windows 跳过 eBPF。包含 Tailscale，不包含独立 WireGuard 端点。上游 Schema 仍可能列出未编译的功能。

Android 本地打包前运行 `node .github/scripts/build-core.mjs android src/packaging/android/bin/sing-box`，二进制不入库。更新工作流按上游标签验证。只变更工具链或标签时，可手动勾选 `rebuild` 重编最新匹配版本。通过 `go version -m src/packaging/android/bin/sing-box` 核对 Go、CGO 和标签，通过 NDK 的 `llvm-readelf -n` 核对 Android API 与 NDK 标识。

## 提交前

- 运行 `git diff --check`，按[本地验证](#本地验证)选择相关检查，在 PR 中说明结果和未覆盖的场景。
- 使用 UTF-8 和仓库规定的换行格式。
- 不提交订阅地址、节点凭据、签名文件、设备日志或本地开发配置。这类内容一旦进入 Git 历史就很难彻底移除。
- 修复缺陷时优先补充覆盖回归场景的测试。
- 提交信息格式见 AGENTS.md 的「Git 提交约束」。

## 本地验证

使用 `tests/verify.sh` 选择与改动相符的范围；它只编排仓库已有检查，不会自动暂存、提交或发布任何文件：

```sh
sh tests/verify.sh quick    # Native、模块 Shell 契约与工作流脚本
sh tests/verify.sh android  # Android 单测（含编辑器）、Lint、Debug 与 DEX 构建
sh tests/verify.sh docs     # 文档内容检查、单测与构建
sh tests/verify.sh full     # 发布前全量验证
```

可组合多个范围，例如 `sh tests/verify.sh quick docs`。各范围的具体命令以 [verify.sh](tests/verify.sh) 和 [ci_verify.sh](tests/ci_verify.sh) 为准。

Host CLI 测试同时用 `NETPROXY_HOME` 与 `NETPROXY_STATE_DIR` 隔离持久目录和瞬态状态，避免写入系统 `/dev/netproxy` 或共享其他测试的服务锁；未设置后者时设备状态目录仍固定为 `/dev/netproxy`。


GitHub Pull Request 会运行同一套无密钥验证。来自 Fork 的代码不会读取签名、发布或 Telegram Secrets，也不会生成 Nightly 包；影响模块或管理器的改动合入 `main` 后，才由 CI 构建签名管理器和模块包。

## CI 脚本语言选择标准

`.github/scripts/` 中混用 Shell 和 JavaScript，遵循以下标准：

### 使用 Shell 的场景

- **纯外部命令调用**（git、sed、7z）
- **少于 30 行的简单逻辑**
- **不需要单元测试的工具脚本**
- **性能敏感的快速操作**

示例：`build-metadata.sh`（17 行）提取版本元信息。

### 使用 JavaScript 的场景

- **复杂的数据处理**（JSON、数组、对象）
- **需要单元测试的业务逻辑**
- **超过 50 行的脚本**
- **需要调用 GitHub API**
- **跨平台一致性要求高**

示例：`ci-changes.mjs`（106 行 + 测试）智能变更检测。

### 决策流程

```
需要调用外部命令？
├─ 是 → 逻辑简单（<30行）？
│  ├─ 是 → Shell ✅
│  └─ 否 → JavaScript + child_process
└─ 否 → 需要单元测试？
   ├─ 是 → JavaScript ✅
   └─ 否 → 任意（倾向 Shell）
```

JavaScript 脚本必须配备 `*.test.mjs`，在 `npm run check` 中执行。

## 报告问题

请通过 GitHub 的“缺陷报告”表单提交可复现问题，并附完整版本、设备环境和最小复现步骤。Issue 公开可见，禁止提交订阅地址、节点凭据、请求头、Token、签名文件或未脱敏诊断数据；优先使用管理器导出的脱敏诊断包。

## 多端管理器

Android、Windows、Linux 和 Web 共用 [管理器工程](src/manager/README.md)。页面、状态和 API 调用优先在共享层修改，系统集成在各平台验证。桌面构建见 [Windows 与 Linux 打包](src/manager/desktop/README.md)。

### Android 管理器

CI 并行构建模块内容、Android 管理器和 Web 面板。Android 按变更范围在同一次 Gradle 调用中执行 Android 单元测试、Lint 和 Release 构建，并启用构建缓存。管理器任务同时构建框架辅助 DEX；模块汇合 APK、DEX 和 Web 面板，文档站 `/panel/` 复用同次构建的面板。管理器 APK 使用 GitHub Secrets 提供的固定密钥签名，发布阶段仅将其追加到标准包，不重复编译或压缩；该 APK 和签名材料不提交到仓库。Android 源码改动会同时触发模块重打包。CI 管理器版本带提交短哈希，不显示安装来源或签名警告；使用同一固定密钥的后续构建可以覆盖升级。构建需要 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS` 和 `ANDROID_KEY_PASSWORD`，纯验证任务不需要签名材料。修改 Android 源码仍需在提交前完成本地构建；涉及 Root、模块命令、快捷设置磁贴、多用户与应用分身、Navigation 动画或 eBPF 时还需真机验证。

## 设备统计与面板

官方构建通过 `.github/scripts/telemetry-flags.mjs` 统一注入项目写入令牌、采集地址、分发渠道与内置 sing-box 版本。只使用仓库变量 `POSTHOG_PROJECT_TOKEN` 和 `POSTHOG_HOST`，不使用个人管理密钥。普通本地构建和 PR 不接收正式参数。测试只使用本机模拟服务和匿名样本。

运行 `node .github/scripts/telemetry-dashboard.mjs` 输出 PostHog 的 `create_from_template_json` 请求体，不执行网络操作。维护者可在授权后向项目的 `POST /api/projects/{project_id}/dashboards/create_from_template_json/` 提交一次，创建新的非公开仪表盘，不覆盖旧版。导入模板编辑器时仅取其中的 `template` 对象。

- 项目时区使用 Asia/Shanghai。四个固定窗口按活跃事件去重，其他图表默认 30 天，使用仪表盘时间和事件属性筛选器（`platform`、`version`）。仅旧活跃事件按 Android、`module_version` 解释；筛选 V9 属性会排除旧数据。
- 版本和系统分布按设备在筛选区间内的最后一次活跃快照归类。功能使用取最后一次 V9 活跃快照，缺失值不算关闭，也不沿用更早的值。
- 启动与意外退出只使用 V9 事件。比较启动耗时须区分触发方式：常规启动包含配置生成、校验；使用已准备快照的重载与恢复从启动快照计时。
- 逐项验证查询与样本，再检查公开分享仅含汇总结果。更新已有仪表盘时保留原链接。只有经授权更换公开地址时，才同步修改 `docs/statistics.md` 中的独立链接和 iframe。不要把项目管理密钥、事件明细或设备标识写入文档站。

## KernelSU 分发

源码和 nightly 保留在本仓库；正式模块通过 [NetProxy-KernelSU](https://github.com/NetProxy-Project/NetProxy-KernelSU) 的不可变 Release 提供给 KernelSU Modules。展示信息维护在根目录 `module.yaml`、`.github/kernelsu/README.md` 和图标中；官方发布 Action 只同步这些文件，不同步源码。

主仓库正式发布成功后，“KernelSU 正式版分发”独立运行，使用官方校验器检查并分发同一 ZIP。分发失败不影响主仓库下载、自动更新和发布通知。

分发失败时只重试分发任务，不要重新打 tag。也可在 Actions 中手动运行“KernelSU 正式版分发”，输入已发布的正式 tag；默认只验证，关闭“只验证，不发布”才会发布。重试不重新构建，已发布版本只核对不可变状态和摘要，不会覆盖。

`DIST_REPO_TOKEN` 使用仅授权分发仓库的 fine-grained PAT：Contents 读写，可选 Administration 只读以预检不可变发布设置。`RESOURCE_UPDATE_TOKEN` 仅授权主仓库：Contents、Pull requests 读写。凭据保存在 GitHub Secrets，按有效期轮换，不写入源码。KernelSU Modules App 只需安装到分发仓库；首次正式分发后，由开发者门户提交收录或转移已有模块。

## Pull Request

- 一次 PR 只处理一个清晰主题。
- 描述修改原因、用户可见变化和验证方式。
- UI 修改请附截图或录屏。
- 不要把格式化、依赖更新和无关重构混入缺陷修复。
