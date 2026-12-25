# 下载与安装

[Android](#android) · [Windows](#windows) · [Linux](#linux) · [更新已有安装](/guide/maintenance)

从 [GitHub Releases](https://github.com/NetProxy-Project/NetProxy/releases/latest) 下载对应平台的安装包。认准文件名末尾的平台和架构，不要下载源码压缩包。每个安装包都包含管理器、后台服务和 sing-box。

正式版和测试版均向 PostHog 发送设备活跃、功能设置和内核稳定性统计。统计使用可跨重装关联的假名标识，不提供关闭开关。详见[隐私政策](/privacy#设备与活跃统计)。

::: warning 已经安装过？
同一目录布局的 V9 更新会保留已有数据。**从 V8 升级必须先备份，再全新安装。** 具体步骤见[更新、备份与重置](/guide/maintenance)。
:::

## Android

**要求**：Android 11 或更高版本、arm64、已安装 Magisk、KernelSU 或 APatch。仅安装管理器 APK 不能在手机上启动代理。

1. 下载 `_android_arm64.zip`，不要解压。在 Root 管理器的模块页选择这个 ZIP。
2. 安装器会尝试安装或更新 NetProxy 管理器。安装期间不要改配置、节点或订阅。
3. 看到「正在后台应用新版本」后等几秒，再打开 NetProxy。若安装器提示重启、后台切换失败或通过 Recovery 安装，请重启手机。

默认只接管本机流量。热点共享、磁贴及 APK 安装失败的处理见 [Android 模块与磁贴](/guide/android-manager)。

## Windows

**要求**：Windows 11 x64，安装时可取得管理员权限。

1. 下载并运行 `_windows_x64.msi`，按系统提示授权。
2. 从开始菜单打开 NetProxy。安装包自带 Java 运行时。安装器已经注册并启动系统服务，不需要手动运行 `netproxyd.exe`，也不需要以管理员身份运行管理器。

如果管理器连不上后台，在 PowerShell 中执行 `Get-Service NetProxy`，确认状态为 `Running`。

## Linux

**实验性支持**：Debian 12+、Ubuntu 24.04+ 或 Fedora 系 x64 桌面。需要 systemd、X11 或 XWayland、`/dev/net/tun` 和 nftables。

在下载目录选择对应的一条命令。目录里如有多个版本，请把通配符换成实际文件名。

::: code-group
```sh [Debian / Ubuntu]
sudo apt install ./NetProxy_*_linux_amd64.deb
```

```sh [Fedora]
sudo dnf install ./NetProxy_*_linux_amd64.rpm
```
:::

从应用菜单打开 NetProxy，不要用 `sudo` 启动图形界面。用 `systemctl status netproxyd` 检查后台是否运行。

## 安装后

全新安装只启动后台，默认不接管流量。先[导入节点并启动代理](/guide/quick-start)。如果已在另一台设备上安装，只需要[连接它的管理 API](/config/http-api)。
