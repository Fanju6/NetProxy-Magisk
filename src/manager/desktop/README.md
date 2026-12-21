# NetProxy Desktop

## Linux x64（实验性）

使用 systemd 的 Debian/Ubuntu 桌面可通过 `sudo apt install ./NetProxy_*_linux_amd64.deb` 安装。安装后直接打开管理器，无需加入服务组或重新登录。详见[安装与排障](https://www.netproxy.store/guide/installation)。

Linux x64 完整检出使用 JDK 25、Go、Node.js、Android SDK、systemd-analyze 和 dpkg-deb，运行 `bash src/packaging/linux/package.sh`。脚本解包验证服务单元、权限、API 与真实内核配置，不启动 TUN。

## Windows 安装与使用

从旧的用户级后台切换时，先备份、停止代理、退出旧后台并卸载旧版。系统服务使用 `%ProgramData%\NetProxy`，不会读取、迁移或删除旧的 `%LOCALAPPDATA%\NetProxy`。

1. Windows 11 x64 安装 `*_windows_x64.msi`。内置 Java、管理器、netproxyd、sing-box 与默认规则。MSI 未做 Authenticode 签名，请核对来源。安装时按系统提示授权。
2. MSI 注册并启动 NetProxy 服务，系统启动时自动运行后台，无需登录或打开管理器。首次安装不会接管网络。导入节点后在仪表盘启动 TUN，按需在设置中开启「开机自启」。
3. 更新或卸载前请保存编辑并从托盘退出管理器。MSI 负责停止后台、更新或移除服务，保留数据。后台停止时等待请求收尾并关闭核心，异常终止由 Job Object 清理受管进程。需要手动维护时使用管理员 PowerShell 的 `Get-Service NetProxy`、`Restart-Service NetProxy` 或 `Stop-Service NetProxy`。

## 桌面托盘与在线面板

- 在支持系统托盘的桌面环境中，最小化或关闭窗口会隐藏到托盘，从托盘菜单恢复或退出管理器。不提供兼容托盘的 Linux 桌面使用常规窗口行为。退出管理器不会关闭代理。
- Windows 与 Linux 仅支持 TUN 接管，保留独立的 mixed 回环入站，不提供 Android 应用代理、eBPF 或 Wi-Fi 策略。
- 原生管理器首次连接 `http://127.0.0.1:9090`，默认密钥 `NETPROXY`。自定义配置后在「重新连接」中输入地址和密钥，验证通过后保存在当前用户的偏好设置中。已有宿主配置不会重置。
- [在线面板](https://www.netproxy.store/panel/)支持同机和私网连接。浏览器可能要求本地网络权限。公开默认密钥配合任意来源允许可达的应用和网页管理整机代理，建议设置独立密钥和来源白名单。详见 [HTTP API](../../../docs/config/http-api.md)。

## Windows 从源码构建

在完整 Git 检出的仓库根目录，使用 Windows x64、PowerShell 7、JDK 25、Go（版本见 go.mod）和 WiX 3.14 或兼容工具链：

```powershell
.\src\packaging\windows\package.ps1 -OutputDirectory .\dist
```

脚本执行桌面测试，构建宿主和锁定版本的 sing-box，在临时数据目录校验默认配置并检查 MSI 内容。安装器使用“主版本.次版本.提交数”区分同一版本的多次构建；文件名和应用内保留完整发布版本。相同输出文件不会被静默覆盖。
