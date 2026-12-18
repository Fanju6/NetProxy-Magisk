# NetProxy Android Manager

这里是 [NetProxy](../../README.md) Android 管理器的源码目录。管理器通过本机 HTTP 调用模块 API，负责服务、节点、订阅、分应用代理、配置和日志等交互。

## 获取应用

- 从 [Releases](https://github.com/Fanju6/NetProxy-Magisk/releases) 下载模块包获取管理器。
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

## 运行要求

- Android 8.0（API 26）或更高版本
- `arm64-v8a` 设备
- Magisk、KernelSU 或 APatch Root 环境
- 已安装兼容版本的 NetProxy 模块

管理器不包含代理核心，不能脱离 NetProxy 模块单独工作。

## 项目结构

```text
src/android/
├── app/                   # Android 应用
├── module-bridge/         # 随模块打包的 Android 平台 DEX
├── gradle/                # 依赖版本与 Gradle Wrapper
├── ARCHITECTURE.md        # Android 分层与边界
└── settings.gradle.kts
```

应用代码按功能域组织：

```text
app/src/main/java/com/fanjv/netproxy/
├── core/                 # 命令契约、依赖容器、模块路径、文本编辑引擎和共享 UI
├── feature/              # dashboard、nodes、subscriptions 等功能域
├── navigation/           # Miuix Nav 路由与主导航状态
├── MainActivity.kt       # Android 与 Compose 入口
└── NetProxyApplication.kt
```

主要数据流：

```text
Compose UI -> ViewModel -> Repository -> ModuleApiClient -> HTTP
```

运行状态由模块管理接口和 sing-box API 提供。Android 管理器不直接修改 Catalog 或 sing-box 运行时文件。详细边界见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 本地构建

准备 Android SDK 37.2（Build Tools 37.0.0）和 JDK 25，然后从仓库根目录执行：

```bash
cd src/android
./gradlew testDebugUnitTest lintDebug assembleDebug :module-bridge:assembleDex
```

Windows PowerShell：

```powershell
cd src/android
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug :module-bridge:assembleDex
```

调试 APK 位于 `app/build/outputs/apk/debug/`。本地 Release APK 未签名；模块包中的管理器由 CI 使用 GitHub Secrets 中的固定密钥签名。密钥库以 Base64 放入 `ANDROID_KEYSTORE_BASE64`，密码和别名分别放入 `ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_PASSWORD`、`ANDROID_KEY_ALIAS`，不得写入源码或本地构建配置后提交。

## 第三方源码

`core/editor` 由 [Scripta](https://github.com/YuKongA/scripta) 改编，作为 Android 管理器的一部分维护。来源见 [NOTICE](../../NOTICE)，[Apache-2.0 许可证](app/src/main/assets/licenses/Scripta-LICENSE.txt) 随 APK 分发。

## 参与贡献

提交修改前请阅读仓库根目录的 [CONTRIBUTING.md](../../CONTRIBUTING.md)。安全问题请遵循 [SECURITY.md](../../SECURITY.md)，不要在公开 Issue 中提交订阅地址、节点凭据或完整日志。

## 许可证

NetProxy 使用 [GNU General Public License v3.0](../../LICENSE)。第三方组件保留各自许可证，详见 [NOTICE](../../NOTICE)。
