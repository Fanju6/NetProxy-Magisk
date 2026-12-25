# NetProxy Manager

这里是 [NetProxy](../../README.md) 多端管理器的源码目录。管理器通过 HTTP 调用模块 API，负责服务、节点、订阅、分应用代理、配置和日志等交互。

## 获取应用

- Debian / Ubuntu x64 使用 [DEB 安装包](desktop/README.md)，由 systemd 管理后台。
- Windows 11 x64 使用 [MSI 安装包](desktop/README.md)，内置运行时和核心。
- 从 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载模块包获取管理器。
- 每个 Release 与 CI 模块包都包含管理器 APK；刷入时可选择安装或更新，也可跳过。

模块包中的 APK 由仓库 CI 从当前源码构建，使用固定密钥签名，APK 和签名材料不提交到仓库。后续使用同一密钥的构建可以直接覆盖升级。管理器不检查安装来源或签名证书，也不显示来源警告；CI 版本名仍带提交短哈希，便于定位构建。

## 功能

- 查看服务状态、流量、CPU、内存和当前节点
- 导入单节点、订阅与本地配置
- 管理订阅流量和更新周期
- 切换节点、自动测速和出站模式
- 配置分应用代理与多用户应用
- 编辑并校验 sing-box 配置
- 查看、脱敏和导出诊断日志
- 通过快捷设置磁贴控制服务

## Android 运行要求

- Android 8.0（API 26）或更高版本
- `arm64-v8a` 设备
- Magisk、KernelSU 或 APatch Root 环境
- 已安装兼容版本的 NetProxy 模块

Android 管理器不包含代理核心，不能脱离 NetProxy 模块单独工作。

## 项目结构

```text
src/manager/
├── android/               # Android 应用
├── shared/                # 三端共用的 Kotlin 与 Compose 实现
├── desktop/               # Windows 与 Linux 桌面入口
├── web/                   # 浏览器入口、资源与静态产物
├── gradle/                # 依赖版本与 Gradle Wrapper
├── ARCHITECTURE.md        # 双端管理器分层与边界
└── settings.gradle.kts
```

`src/netproxyd/android-platform/` 是模块运行时使用的 DEX 源码，复用本工程的 Gradle 工具链，不打入管理器 APK。

应用代码按功能域组织：

```text
shared/src/commonMain/kotlin/com/fanjv/netproxy/
├── NetProxyApp.kt        # 共享主题、连接、导航与页面装配
├── core/                 # HTTP、配置、依赖、编辑引擎和共享组件
├── feature/              # 按功能域组织的页面、ViewModel 与仓库
└── navigation/           # Miuix Nav 路由与主导航状态
```

主要数据流：

```text
Compose UI -> ViewModel -> Repository -> NetProxyApiClient -> HTTP
```

运行状态由模块管理接口和 sing-box API 提供。Android 管理器不直接修改 Catalog 或 sing-box 运行时文件。详细边界见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 本地构建

准备 Android SDK 37.2（Build Tools 37.0.0）和 JDK 25，然后从仓库根目录执行：

```bash
cd src/manager
./gradlew :android:testDebugUnitTest :shared:testAndroidHostTest :web:compileKotlinWasmJs :android:lintDebug :android:assembleDebug :android-platform:assembleDex
```

Windows PowerShell：

```powershell
cd src/manager
.\gradlew.bat :android:testDebugUnitTest :shared:testAndroidHostTest :web:compileKotlinWasmJs :android:lintDebug :android:assembleDebug :android-platform:assembleDex
```

调试 APK 位于 `android/build/outputs/apk/debug/`。本地 Release APK 未签名；模块包中的管理器由 CI 使用 GitHub Secrets 中的固定密钥签名。密钥库以 Base64 放入 `ANDROID_KEYSTORE_BASE64`，密码和别名分别放入 `ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_PASSWORD`、`ANDROID_KEY_ALIAS`，不得写入源码或本地构建配置后提交。

## Web 管理器

模块包的 `webroot/index.html` 是 KernelSU 的内置入口；浏览器也可使用独立部署的在线管理面板。两处均使用下述 Wasm 生产构建，通过同一 REST API 和 SSE 连接模块，不通过 Root Shell 转发。

Web 和 Android 共用仪表盘、代理、资源、设置、入站、应用代理、代理规则、外观、日志、关于和 JSON 编辑器。Web 的应用清单及图标来自所连接的模块；入站接口名可手动输入，不读取浏览器所在设备的网卡。外观偏好各平台独立保存。Web 下载脱敏诊断包，Android 继续提供系统保存和分享。

在 `src/manager` 下使用本机 Node.js 24 或更新版本运行 `./gradlew :web:wasmJsBrowserDevelopmentRun`。生产构建另需将 Binaryen 的 `wasm-opt` 放入 PATH，再执行 `./gradlew :web:wasmJsBrowserDistribution`。静态产物位于 `web/build/dist/wasmJs/productionExecutable/`。Windows 可用 `.\gradlew.bat` 执行相同任务。

Wasm 链接阶段内存不足时，单独运行 Web 构建并追加 `-Pkotlin.daemon.jvmargs=-Xmx4g --max-workers=2`。

生产构建保留 Wasm 体积优化，不使用 `--fast-math`。Compose 使用 NaN 表示未指定的尺寸；破坏这一语义会使开关和出站模式消失。入口按内容指纹引用 JS、预加载 Wasm 与内置字体。按目录整体部署，不要重命名资源或只替换单个文件。

- 在线面板：为 `/panel/` 的静态文件开启 [Brotli 协商](https://developers.cloudflare.com/speed/optimization/content/compression/)，保留 gzip 回退。Wasm 返回 `Content-Type: application/wasm`；以实际响应的 `Content-Encoding` 和传输字节数为准。GitHub Pages 不会因同目录存在 `.br` 就自动选用它，模块也不分发重复的压缩文件。
- 缓存：只对带内容指纹的 `/panel/*.wasm`、`/panel/netproxy.*.js` 设置长期缓存。入口 `/panel/`、`/panel/index.html` 和未带指纹的 Compose 资源应重新验证。发布时同步刷新入口与未带指纹的资源，不缓存 API、事件流或认证响应。
- CI 用 Chrome 在隔离的 `/panel/` 路径模拟 API，检查生产首屏控件、页面切换和重复请求。首屏预算为原始 17 MiB、gzip 5.75 MiB、Brotli 6 级 5 MiB。启动耗时仅作同环境对比。复测时提供 `playwright-core`（版本见构建工作流）和 Chrome，执行 `node web/check-production.cjs web/build/dist/wasmJs/productionExecutable`；可用 `CHROME_BIN` 指定浏览器路径。

浏览器自动尝试上次验证通过的 API 地址（首次使用默认地址），失败时才打开底部连接弹层。使用自定义密钥时，刷新后需要重新输入。关闭弹层后仍可进入仪表盘和设置。手机回环地址只适合同机访问；跨设备需按 [HTTP API 文档](../../docs/config/http-api.md) 配置监听与 Origin，并允许浏览器访问本地网络。密钥只保留在当前页面会话内，不写入 URL 或浏览器持久存储。

Web 预览的内置字体为 [Noto Sans SC](https://github.com/google/fonts/tree/main/ofl/notosanssc) 常规字重子集，包含内置界面文案与基础标点，受随产物附带的 SIL OFL 1.1 许可约束。不影响 Android 系统字体。

## 第三方源码

`core/editor` 由 [Scripta](https://github.com/YuKongA/scripta) 改编，作为共享编辑器维护。来源见 [NOTICE](../../NOTICE)，[Apache-2.0 许可证](android/src/main/assets/licenses/Scripta-LICENSE.txt) 随 APK 与 Web 产物分发。

## 参与贡献

提交修改前请阅读仓库根目录的 [CONTRIBUTING.md](../../CONTRIBUTING.md)。安全问题请遵循 [SECURITY.md](../../SECURITY.md)，不要在公开 Issue 中提交订阅地址、节点凭据或完整日志。

## 许可证

NetProxy 使用 [GNU General Public License v3.0](../../LICENSE)。第三方组件保留各自许可证，详见 [NOTICE](../../NOTICE)。
