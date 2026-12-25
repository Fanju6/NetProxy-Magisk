---
description: NetProxy 的设备要求、模块安装、数据保留方式、管理器安装与升级步骤。
---

# 安装与升级

::: warning 从 V8 升级到 V9 需要全新安装
请先备份节点和订阅信息，停止服务，卸载旧模块和管理器。重启 Android 设备后安装新版并重新导入资源。不要覆盖安装或还原旧配置目录。

自动保留数据仅适用于采用相同目录布局的 V9 更新。
:::

官方发布包和 nightly 的三端后台默认向 PostHog 发送设备活跃、功能设置和核心稳定性统计，使用可跨重装关联的假名标识，不提供关闭开关。安装前请阅读[采集范围与隐私政策](/privacy#设备与活跃统计)。

## 安装位置和用户数据

| 平台 | 程序 | 用户数据 |
| --- | --- | --- |
| Android Root | `/data/adb/modules/netproxy` | `/data/adb/netproxy` |
| Windows 11 x64 | `%ProgramFiles%\NetProxy` | `%ProgramData%\NetProxy` |
| Linux x64 | `/opt/netproxy` | `/var/lib/netproxy` |

各平台都在数据目录的 `config/` 编辑配置，`data/catalog/` 保存分组和订阅，`data/singbox/` 保存内核状态，`logs/` 存放日志。备份前先停服并退出宿主。配置和 Catalog 可能含有密钥，勿公开上传。不要跨设备复制 API 凭据、入站配置或运行时文件。卸载程序不会主动清除独立数据目录。

## Windows

安装 Release 的 `_windows_x64.msi`，按系统提示授权。安装器注册并启动 NetProxy 系统服务，管理器无需提权。首次安装后导入节点并手动启用 TUN。升级或卸载前请关闭管理器，安装器会自动停止服务。可在管理员 PowerShell 中用 `Get-Service NetProxy` 检查后台。

## 管理连接

Android、Windows 和 Linux 管理器默认连接 `http://127.0.0.1:9090`，密钥为 `NETPROXY`。管理 API 的监听地址、密钥及 CORS 设置位于 `config/netproxy.json` 的 `api` 对象中。可在「设置 → 服务与更新 → 服务端设置」中修改，再通过「连接设置」重连。

三端使用同一份 `config/singbox/config.json` 主配置模板。全新安装或重置主配置时，Service API（9091）和 Clash API（9092）的默认密钥均为 `NETPROXY`。两个内核接口与管理 API 的密钥可分别修改。保留配置升级不会改写已有密钥。

**默认密钥公开，默认允许所有网页来源。** 能访问 API 的本机程序或网页可以管理整机代理、读取节点和订阅。建议使用独立密钥并配置来源白名单，详见 [HTTP API](/config/http-api)。

## 升级与重置

三端首次安装自动初始化，后续安装保留用户数据。关闭桌面窗口即退出管理器，不会停止后台或代理。

进入「设置 → 服务与更新 → 版本更新」，选择正式版（默认）或测试版，再点「检查更新」。通道保存在当前客户端，不会更改 Root 管理器的更新源。仅当所选通道的构建号更高时才弹窗询问是否下载；从测试版切回正式版不会自动降级。原生管理器从 GitHub 获取对应安装包，核对大小与 SHA-256 后再交给系统。校验值来自同一发布源，不等同于独立的代码签名。

- **Windows / Linux**：保存未完成的编辑。管理器打开 MSI 或系统关联的 DEB / RPM 安装程序后退出，按系统提示完成升级。升级可能短暂中断代理。如果没有图形安装程序，请从对应的 [正式版](https://github.com/NetProxy-Project/NetProxy/releases/latest) 或 [测试版](https://github.com/NetProxy-Project/NetProxy/releases/tag/nightly) 发布页手动下载。
- **Android 10 及以上**：校验通过后，NetProxy 将完整模块 ZIP 保存到系统「下载」目录，并尝试打开 KernelSU、APatch 或 Magisk。若有多个可用的管理器，请先选择一个，再确认安装。若未进入安装界面（例如管理器已隐藏或系统拦截跳转），请在 Root 管理器中手动选择该 ZIP。NetProxy 管理器不申请 Root 权限。
- **Android 9 及以下**：在更新弹窗中打开对应的发布页，手动下载安装。
- **Web 面板**：检查到更新后可打开对应的官方发布页，不在浏览器所在设备或远程主机上执行安装。

「服务与更新」还可以设置开机自启、修改客户端连接、单独重置主配置、入站或网络匹配。重置主配置会覆盖自定义策略组、规则和内核 API 设置；重置入站会覆盖应用策略。请先备份配置。重置不影响节点、订阅及管理 API 凭据。重置后端时建议先停服。

「网络匹配」支持手动输入 Wi-Fi 名称，Windows 也可以搜索已保存的配置。读取当前 SSID 可能需要系统位置权限。「入站设置 → 应用代理」可勾选应用，具体范围及限制见[分应用策略](/guide/transparent-proxy#分应用代理)。

## Linux x64（实验性）

适用于使用 systemd 的 Debian 12+、Ubuntu 24.04+ 或 Fedora 系桌面系统，需要 X11 或 XWayland、`/dev/net/tun` 和内核 nftables 支持。下载 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 中的 `_linux_amd64.deb` 或 `_linux_amd64.rpm`，在普通用户的终端执行（当前目录只保留一个对应安装包）：

```sh
sudo apt install ./NetProxy_*_linux_amd64.deb
# Fedora 系使用以下命令代替 apt
sudo dnf install ./NetProxy_*_linux_amd64.rpm
```

安装后直接从应用菜单打开 NetProxy，不需要加入服务组。不要用 sudo 启动图形界面。

- systemd 启动 `netproxyd.service`，管理器自动连接。首次安装不接管流量，导入节点后从仪表盘启动。设置中的开机启动决定后台启动时是否同时启动内核，关闭窗口不会停止代理。
- TUN 要求 `auto_route`，默认开启 `auto_redirect`，可在入站设置关闭。eBPF 为实验性选项，需内核、网卡及系统安全策略支持。避免与其他透明代理同时运行。
- 连接失败时用 `systemctl status netproxyd` 检查后台，并核对 `/var/lib/netproxy/config/netproxy.json` 中 `api` 对象的地址和密钥。
- 升级或卸载前请先停止代理。用 `sudo apt remove netproxy` 或 `sudo dnf remove netproxy` 卸载，独立数据目录和系统账户保留。

## Android 安装前准备

- 内置 sing-box 面向 `arm64-v8a` Android 11（API 30）及以上设备构建，管理器 APK 的最低安装版本仍为 Android 8.0（API 26）
- Magisk、KernelSU 或 APatch，以及可用的 Root 权限
- 满足所选 eBPF 或 TUN 入站要求的内核与网络能力

首次安装时，默认使用 TUN 接管本机流量，不接管热点或 USB 共享。TUN 使用 `auto_route` 与 `auto_redirect`，需要设备具备相应 TUN、路由、iptables/ip6tables 和 NFQUEUE 能力。保留现有数据升级时沿用已选后端；也可在入站设置手动切换到 eBPF。要求与验证边界见[入站配置](/config/inbound)。

## 安装包

Release 与 CI 统一提供 `NetProxy_<版本>_<构建号>_android_arm64.zip`，包含模块和当前源码构建的 Android 管理器 APK。模块自更新也下载此包，安装器将自动尝试更新管理器。

## 刷入模块

1. 从 [GitHub Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载模块包。
2. 在 Root 管理器中选择并安装。
3. 安装器自动识别并保留已有数据，同时覆盖安装内置管理器。若系统拒绝安装管理器，会显示原因并继续安装模块，不卸载原应用、不清除数据、不强制降级。

::: warning 安装期间不要修改数据
安装完成前，请勿编辑模块配置、节点或订阅。保留模式要求当前配置文件与 Catalog 完整；缺少文件或存在未完成的写入时会中止安装，不会自动改为全新安装。请先备份并检查数据，修复后再更新。
:::

在已开机的设备上，首次安装和覆盖更新通常都无需重启。看到“正在后台应用新版本”后，请等待几秒再打开管理器。首次安装只启动后台，不自动开启代理；覆盖更新会尝试恢复之前的代理启停状态。若安装脚本明确提示重启、后台切换未完成，或使用 Recovery 安装，请重启设备应用新版本。

## Android 第一次启动

模块默认不会自动启动服务。安装后请：

1. 安装并打开 Android 管理器。
2. 在“资源”页导入本地节点或添加订阅。
3. 在“代理”页保留自动选择或指定默认节点。
4. 返回仪表盘启动服务。
5. 确认状态为“运行中”后，再按需要开启自动启动。

下一步见[快速开始](/guide/quick-start)。

### Google 联网兼容

模块启用时，Android 启动完成约一分钟后自动检查一次。安装或升级成功热激活时也会立即在后台检查一次，无需重启；若新版本仍在暂存，等下次开机。无需安装管理器，也不受代理启停或自启设置影响：

- 红魔、努比亚和中兴：只移除厂商专用 `zte_fw_gms` 链中明确匹配主用户 Google Play 服务或商店的单应用拦截规则。
- 使用已识别厂商 BPF 程序的 ColorOS 16 和 17（一加、OPPO，arm64）：检测到系统自动限制、且没有手动设置标记时，只移除主用户 Google Play 服务、商店和 Google 配置更新器对应的拦截记录。保留共享防火墙规则、DNS 规则和其他应用记录。

不识别的固件或规则保持原样。如果切网时 ROM 重新施加拦截，模块不会持续移除。

参考：[ColorOS-Google-Firewall-Fixer](https://github.com/CHIZI-0618/ColorOS-Google-Firewall-Fixer) · [红魔实机规则记录](https://zhuangzhuang.io/2026/07/23/1784773676389)

## V9 后续更新

- 「保留现有数据」同时保留 `config/netproxy.json`、`data/singbox` 和 `data/telemetry`。
- 运行时配置会根据持久设置重新生成，不需要备份。
- 内置远程规则随程序更新；用户本地规则和 Catalog 属于持久数据。
- Android 热切换后恢复更新前的服务启停状态；切换失败时尝试恢复原宿主和服务。
