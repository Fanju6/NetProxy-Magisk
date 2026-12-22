<p align="center">
  <img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/N.svg" alt="NetProxy Logo" width="120" />
</p>

<h1 align="center">NetProxy</h1>

<p align="center">
  <strong>基于 sing-box 的跨平台透明代理平台</strong><br>
  Android · Windows · Linux · Web · 节点与订阅 · 统一管理
</p>

<p align="center">
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">
    <img src="https://img.shields.io/github/v/release/NetProxy-Project/NetProxy?style=flat-square&label=Release&color=blue" alt="Latest Release" />
  </a>
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">
    <img src="https://img.shields.io/github/downloads/NetProxy-Project/NetProxy/total?style=flat-square&color=green" alt="Downloads" />
  </a>
  <img src="https://img.shields.io/badge/Core-sing--box-blueviolet?style=flat-square" alt="sing-box Core" />
</p>

<p align="center">
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">下载模块与管理器</a> ·
  <a href="https://www.netproxy.store/">使用文档</a> ·
  <a href="https://www.netproxy.store/panel/">在线管理面板</a> ·
  <a href="https://github.com/NetProxy-Project/NetProxy/tree/main/src/manager">管理器源码</a> ·
  <a href="https://t.me/NetProxy_Magisk">Telegram</a>
</p>

<p align="center">
  中文 | <a href="https://github.com/NetProxy-Project/NetProxy/blob/main/README_EN.md">English</a>
</p>

---

## 项目简介

NetProxy 是基于 sing-box 的跨平台透明代理工具，提供 Android、Windows、Linux 客户端和可独立连接设备 API 的 Web 面板。各端共用管理界面、业务逻辑与 REST + SSE API。

Android 通过 Magisk、KernelSU 或 APatch 模块运行，支持 eBPF 与 TUN；Windows 和 Linux x64 使用内置 TUN 后台。节点与订阅在服务停止时仍可浏览和编辑。

## 界面预览

Android 管理器：

<div align="center">
  <img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/Screenshot.jpg" width="60%" alt="NetProxy Android 管理器界面预览" />
</div>

Windows、Linux 与 Web 面板使用同一套管理界面；Web 面板可直接连接设备 API，无需额外账号或中转服务。

## 主要功能

- **跨平台管理**：Android、Windows、Linux 和 Web 共用界面与业务逻辑，通过 HTTP REST API 和 SSE 连接后台。
- **透明代理**：Android 支持 eBPF 或 TUN；Windows 与 Linux 使用 TUN 接管 TCP、UDP 与 DNS。
- **节点与订阅**：导入节点链接、节点文本、Clash YAML 和 sing-box JSON；支持订阅筛选、请求头、流量信息与自动更新。
- **节点选择与测速**：停服时可设置下次启动的默认节点；运行时可切换节点、按组测速或使用自动选择。
- **Android 分应用代理**：黑名单 / 白名单，按 Android 用户分别配置，支持应用分身。
- **网络策略**：规则、代理、直连三种默认模式，按 Wi-Fi 名称和实际出口自动切换。
- **配置与诊断**：编辑 sing-box 配置、本地规则，查看运行时配置与日志，导出脱敏诊断包。

## 安装与开始使用

官方发布包和 nightly 的三端后台默认发送假名化设备活跃、功能设置和核心稳定性统计，不提供关闭开关。安装前请阅读[采集范围与隐私政策](https://www.netproxy.store/privacy)。

管理 API 默认仅监听本机，使用公开密钥 `NETPROXY` 并允许任意网页来源。建议更换独立密钥并限制[允许的来源](https://www.netproxy.store/config/http-api)，尤其是在多用户设备上。

**从 V8 升级到 V9 需要全新安装。** 请先备份节点和订阅，卸载旧模块与管理器，重启 Android 设备后再安装新版。

### Windows 11 x64

从 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载 `*_windows_x64.msi`。安装时注册 NetProxy 系统服务，管理器以普通权限运行。导入节点后在仪表盘开启 TUN，可在设置中启用开机自启。详见 [Windows 说明](https://github.com/NetProxy-Project/NetProxy/blob/main/src/manager/desktop/README.md)。

### Linux x64（实验性）

Debian / Ubuntu 使用 `_linux_amd64.deb`，内置运行时、管理器及 TUN 后台。安装后可直接打开管理器，详见[安装说明](https://www.netproxy.store/guide/installation)。

### Android

运行环境为 `arm64-v8a` Android 11（API 30）及以上设备与 Magisk、KernelSU 或 APatch，使用 Root 权限接管流量。

全新安装默认使用 TUN 接管本机流量，可在“设置 → 入站设置”中切换至 eBPF。保留数据升级沿用所选后端。设备能力要求与安装选项见[安装与升级](https://www.netproxy.store/guide/installation)。

1. 从 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载 `NetProxy_<版本>_<构建号>.zip`，内含模块和 Android 管理器。
2. 在 Root 管理器中刷入，按提示选择数据保留方式及是否安装管理器；等待安装完成。
3. 打开 Android 管理器，自动连接模块，在“资源”页导入节点或添加订阅。
4. 在“代理”页保留自动选择或指定默认节点，返回“仪表盘”启动服务。

服务默认手动启动，开机自启可在“设置”中开启。首次配置参阅[快速开始](https://www.netproxy.store/guide/quick-start)。

## 使用文档

| 内容 | 文档 |
|---|---|
| 安装与首次配置 | [安装与升级](https://www.netproxy.store/guide/installation) · [快速开始](https://www.netproxy.store/guide/quick-start) |
| 节点、订阅与测速 | [节点与订阅](https://www.netproxy.store/guide/nodes-subscriptions) |
| 入站、分应用与共享网络 | [入站配置](https://www.netproxy.store/config/inbound) · [eBPF](https://www.netproxy.store/config/ebpf) · [TUN](https://www.netproxy.store/config/tun) |
| 网络自动切换 | [Wi-Fi 自动策略](https://www.netproxy.store/guide/wifi-policy) |
| 路由、DNS 与策略组 | [配置参考](https://www.netproxy.store/config/singbox) · [策略分组](https://www.netproxy.store/config/policy-groups) |
| 故障排查与问题反馈 | [常见问题与诊断](https://www.netproxy.store/guide/faq) |

[更新日志](https://www.netproxy.store/changelog) · [隐私政策](https://www.netproxy.store/privacy)

## 奶屁伙伴

<p align="center">
  <a href="https://www.netproxy.store/mascot/dragon"><img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/mascots/dragon/base.svg" width="144" alt="薄荷色像素奶屁龙" /></a>
  <a href="https://www.netproxy.store/mascot/niang"><img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/mascots/niang/stickers/16-leave-it.png" width="144" alt="长发蓝蝴蝶结的奶屁娘：交给我" /></a>
</p>

**奶屁龙**，通路工坊的开路员。爱挖洞，也爱打盹，偶尔会把出口挖到饼干柜里。

**奶屁娘**，通路工坊的主人。讲究、有点傲娇，嘴上问着“日志呢？”，手里已经递来一杯热饮。

[工坊故事](https://www.netproxy.store/mascot/) · [表情包](https://www.netproxy.store/mascot/stickers) · [股东名册](https://www.netproxy.store/mascot/supporters)

## 源码结构

```text
VERSION               全平台版本源
src/defaults/         共用配置、离线规则与初始分组
src/packaging/android/ Android Root 模块
src/packaging/windows/ Windows x64 安装包
src/packaging/linux/   Linux x64 DEB 与 systemd 服务
src/netproxyd/        Go 后台服务
src/netproxyd/android-platform/  模块调用的 Android 平台桥接 DEX
src/manager/shared/   Android、Web、Windows 与 Linux 共享 UI、状态及 API
src/manager/android/  Android 应用入口与系统适配
src/manager/web/      Web 入口与浏览器适配
src/manager/desktop/  Windows / Linux 桌面入口
docs/                用户文档站
tests/               契约与回归测试
```

开发流程与验证方法见[贡献指南](https://github.com/NetProxy-Project/NetProxy/blob/main/CONTRIBUTING.md)，架构和跨组件契约见[ARCHITECTURE.md](https://github.com/NetProxy-Project/NetProxy/blob/main/ARCHITECTURE.md)，构建方法见[管理器说明](https://github.com/NetProxy-Project/NetProxy/blob/main/src/manager/README.md)。

## 鸣谢

| 项目 | 用途 |
|------|------|
| [reF1nd/sing-box](https://github.com/reF1nd/sing-box) | 当前代理核心 |
| [SagerNet/sing-box](https://github.com/SagerNet/sing-box) | 上游 sing-box 项目 |
| [Proxylink](https://github.com/Fanju6/Proxylink) | NetProxy 内部节点转换能力的原始项目 |
| [AsteriskNG](https://github.com/Asterisk4Magisk/AsteriskNG) | Android eBPF 实现参考 |
| [v2rayNG](https://github.com/2dust/v2rayNG) | 节点解析实现参考 |

同时感谢曾为早期版本提供核心能力或实现参考的 [CHIZI-0618/sing-box](https://github.com/CHIZI-0618/sing-box)、[Xray-core](https://github.com/XTLS/Xray-core)、[AndroidTProxyShell](https://github.com/CHIZI-0618/AndroidTProxyShell)、[IPSET_LKM](https://github.com/TanakaLun/IPSET_LKM) 与 [KsuWebUIStandalone](https://github.com/KOWX712/KsuWebUIStandalone)。

## 交流与贡献

- [Telegram 群组](https://t.me/NetProxy_Magisk)
- [提交 Issue](https://github.com/NetProxy-Project/NetProxy/issues)
- [提交 Pull Request](https://github.com/NetProxy-Project/NetProxy/pulls)

## 许可证

[GPL-3.0 License](https://github.com/NetProxy-Project/NetProxy/blob/main/LICENSE)

## Star

[![Star History Chart](https://star-history.dera.page/svg?repos=NetProxy-Project/NetProxy&type=date&legend=top-left)](https://star-history.dera.page/#NetProxy-Project/NetProxy&type=date&legend=top-left)
