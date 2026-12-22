---
description: NetProxy 的设备要求、模块安装、数据保留方式、管理器安装与升级步骤。
---

# 安装与升级

::: warning 从 V8 升级到 V9 需要全新安装
请先备份节点和订阅信息，停止服务，卸载旧模块和管理器。重启 Android 设备后安装新版并重新导入资源。不要覆盖安装或还原旧配置目录。

下文的数据保留选项仅适用于采用相同目录布局的 V9 更新。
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

安装 Release 的 `_windows_x64.msi`，按系统提示授权。安装器注册并启动 NetProxy 系统服务，管理器无需提权。首次安装后导入节点并手动启用 TUN。升级或卸载前请从托盘退出管理器，安装器会自动停止服务。可在管理员 PowerShell 中用 `Get-Service NetProxy` 检查后台。

## 桌面管理连接

Windows 和 Linux 管理器默认连接 `http://127.0.0.1:9090`，密钥为 `NETPROXY`。API 监听地址、密钥及 CORS 设置位于 `config/netproxy.json` 的 `api` 对象中。修改后在「重新连接」中填写回环地址和密钥。

**默认密钥公开，默认允许所有网页来源。** 能访问 API 的本机程序或网页可以管理整机代理、读取节点和订阅。建议使用独立密钥并配置来源白名单，详见 [HTTP API](/config/http-api)。

## 桌面托盘

Windows 和支持系统托盘的 Linux 桌面中，最小化或关闭窗口会隐藏到托盘。选择「打开 NetProxy」恢复窗口，或选择「退出 NetProxy」退出管理器。退出管理器不会停止代理。没有兼容托盘时，最小化保留在任务栏，关闭窗口退出管理器。

## Linux x64（实验性）

适用于使用 systemd 的 Debian 12+、Ubuntu 24.04+ 桌面系统，需要 X11 或 XWayland、`/dev/net/tun` 和内核 nftables 支持。下载 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 中的 `_linux_amd64.deb`，在普通用户的终端执行（当前目录只保留一个对应安装包）：

```sh
sudo apt install ./NetProxy_*_linux_amd64.deb
```

安装后直接从应用菜单打开 NetProxy，不需要加入服务组。不要用 sudo 启动图形界面。

- systemd 启动 `netproxyd.service`，管理器自动连接。首次安装不接管流量，导入节点后从仪表盘启动。设置中的开机启动决定后台启动时是否同时启动内核，关闭窗口不会停止代理。
- 仅支持 TUN，要求 `auto_route` 和 `auto_redirect`。不支持 Android 应用、eBPF 或 Wi-Fi 策略。避免与其他透明代理同时运行。
- 连接失败时用 `systemctl status netproxyd` 检查后台，并核对 `/var/lib/netproxy/config/netproxy.json` 中 `api` 对象的地址和密钥。
- 升级或卸载前请先停止代理。用 `sudo apt remove netproxy` 卸载，独立数据目录和系统账户保留。

## Android 安装前准备

- 内置 sing-box 面向 `arm64-v8a` Android 11（API 30）及以上设备构建，管理器 APK 的最低安装版本仍为 Android 8.0（API 26）
- Magisk、KernelSU 或 APatch，以及可用的 Root 权限
- 满足所选 eBPF 或 TUN 入站要求的内核与网络能力

全新安装或选择「仅保留节点与订阅」时，默认使用 TUN 接管本机流量，不接管热点或 USB 共享。TUN 使用 `auto_route` 与 `auto_redirect`，需要设备具备相应 TUN、路由、iptables/ip6tables 和 NFQUEUE 能力。保留现有数据升级时沿用已选后端；也可在入站设置手动切换到 eBPF。要求与验证边界见[入站配置](/config/inbound)。

## 安装包

Release 与 CI 统一提供 `NetProxy_<版本>_<构建号>.zip`，包含模块和当前源码构建的 Android 管理器 APK。模块自更新也下载此包，安装管理器为可选步骤。

## 刷入模块

1. 从 [GitHub Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载模块包。
2. 在 Root 管理器中选择并安装。
3. 升级时选择安装方式：
   - **保留现有数据**：保留节点、订阅、模块日志及整个用户配置目录，包括模块设置、入站与共用应用策略、主配置、本地规则、自定义文件与核心持久状态。内置远程规则随安装包更新。
   - **仅保留节点与订阅**：保留 Catalog 与模块日志，配置、本地规则及核心持久状态恢复默认。用于保留节点但重新配置模块。
   - **全新安装**：不保留现有节点、订阅、配置或模块日志，使用安装包默认内容。
4. 音量键加循环选择，音量键减确认。未操作时，10 秒后默认保留现有数据；开始选择后，20 秒内未确认会取消安装。全新安装需要再次按音量键减确认，10 秒未确认会取消。
5. 选择是否安装管理器：音量键加循环选择安装或更新、跳过，音量键减确认，10 秒未操作默认安装；开始选择后，20 秒内未确认会取消安装。无论是否已安装管理器，都会执行你的选择；覆盖更新使用固定签名并保留应用数据。

管理器安装失败会显示系统返回的原因，模块安装继续。安装器不会卸载原应用、清除数据或强制降级；选择跳过则不改变现有管理器。

::: warning 安装期间不要修改数据
安装完成前，请勿编辑模块配置、节点或订阅。保留模式要求当前配置文件与 Catalog 完整；缺少文件或存在未完成的写入时会中止安装，不会自动改为全新安装。请先备份并检查数据，或主动选择其他安装方式。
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
