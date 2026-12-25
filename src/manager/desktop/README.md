# NetProxy Desktop

桌面发布任务使用 JetBrains Runtime SDK 25（JBRSDK，不含 JCEF）作为 `JAVA_HOME`，由 Compose 打包对应的运行时，用户无需另装 Java。Windows 始终使用独立的系统标题栏，应用导航在标题栏下方。标题栏与边框跟随应用配色，高对比度模式下使用系统配色。Linux 保留系统窗口装饰，在支持的窗口管理器上可从应用顶栏空白处拖动。普通 JDK 25 仍可构建，缺少 JBR 窗口能力时使用原生窗口。

## Linux x64

使用 systemd 的 Debian/Ubuntu 桌面可通过 `sudo apt install ./NetProxy_*_linux_amd64.deb` 安装。Fedora 系桌面使用 `sudo dnf install ./NetProxy_*_linux_amd64.rpm`。升级自动保留原数据。安装后直接打开管理器，无需加入服务组或重新登录。

Linux x64 完整检出使用 JDK 25、Go、Node.js、Android SDK、systemd-analyze、dpkg-deb 和 rpmbuild，运行 `bash src/packaging/linux/package.sh`。脚本解包验证服务单元、权限、API 与真实内核配置，不启动 TUN。

## Windows 安装与使用

1. Windows 11 x64 打开 `*_windows_x64.msi`，确认「安装」或「更新」并按系统提示授权。安装包内置 Java、管理器、netproxyd、sing-box 与默认规则，升级保留已有数据。若以管理员身份启动安装器或静默安装，完成后请从开始菜单打开 NetProxy。MSI 未做 Authenticode 签名，请核对来源。
2. MSI 注册并启动 NetProxy 服务，系统启动时自动运行后台，无需登录或打开管理器。首次安装不会接管网络。导入节点后在仪表盘启动 TUN，按需在设置中开启「开机自启」。
3. 更新前请保存编辑。点击「更新」后，安装器会请求退出安装目录中的 NetProxy 管理器；若仍在运行，请手动退出后重试。静默安装或卸载前请先退出管理器。MSI 负责停止后台、更新或移除服务，保留 `%ProgramData%\NetProxy` 中的数据。后台停止时等待请求收尾并关闭核心，异常终止由 Job Object 清理受管进程。需要手动维护时使用管理员 PowerShell 的 `Get-Service NetProxy`、`Restart-Service NetProxy` 或 `Stop-Service NetProxy`。

## 管理器与在线面板

- 关闭窗口即退出管理器，不影响后台。「设置 → 服务与更新」可重新连接 API、检查更新、按项恢复默认配置。确认更新后，管理器下载并校验所选更新通道中对应平台的安装包，打开系统安装程序后退出。Linux 需要已关联 DEB 或 RPM 的图形安装器。
- Windows、Linux 默认使用 TUN，保留 mixed 回环入站。Linux 可选择实验性 eBPF。网络匹配支持手动录入 SSID，Windows 还可选择已保存的 WLAN 配置。按程序筛选使用[应用代理](../../../docs/guide/transparent-proxy.md)，按进程路径指定出站使用[代理规则](../../../docs/config/routing.md)。
- 原生管理器首次连接 `http://127.0.0.1:9090`，默认密钥 `NETPROXY`。自定义配置后在「重新连接」中输入地址和密钥，验证通过后保存在当前用户的偏好设置中。已有宿主配置不会重置。
- 在线面板支持同机和私网连接。浏览器可能要求本地网络权限。公开默认密钥配合任意来源允许可达的应用和网页管理整机代理，建议设置独立密钥和来源白名单。详见 [HTTP API](../../../docs/config/http-api.md)。

## Windows 从源码构建

在完整 Git 检出的仓库根目录，使用 Windows x64、PowerShell 7、JDK 25、Go（版本见 go.mod）、.NET Framework 4.x 自带的 C# 编译器和 WiX 3.14（含 SDK）或兼容工具链：

```powershell
.\src\packaging\windows\package.ps1 -OutputDirectory .\dist
```

脚本执行桌面测试，构建宿主和锁定版本的 sing-box，在临时数据目录校验默认配置并检查 MSI 内容。安装器使用“主版本.次版本.提交数”区分同一版本的多次构建；文件名和应用内保留完整发布版本。相同输出文件不会被静默覆盖。
