<p align="center">
  <img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/N.svg" alt="NetProxy Logo" width="120" />
</p>

<h1 align="center">NetProxy</h1>

<p align="center">
  <strong>基于 sing-box 的跨平台透明代理工具</strong><br>
  Android · Windows · Linux · Web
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

NetProxy 是基于 sing-box 的跨平台透明代理工具，支持 Android、Windows、Linux 和 Web 面板。

## 界面预览

<div align="center">
  <img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/Screenshot.jpg" width="60%" alt="NetProxy Android 管理器界面预览" />
</div>

## 主要功能

- **透明代理**：Android、Linux 支持 TUN 和 eBPF，Windows 使用 TUN。Android eBPF 也支持热点和 USB 共享网络。
- **节点与订阅**：导入节点链接、文本、Clash YAML 或 sing-box JSON，管理订阅筛选、请求头和自动更新。
- **策略组与测速**：切换节点、测试延迟，使用自动选择或自定义策略组。
- **分应用代理**：Android 按用户和应用接管；Windows、Linux 按可执行文件名设置黑白名单。
- **配置与诊断**：编辑 sing-box 配置和代理规则，查看日志并导出诊断信息。

## 安装与开始使用

[隐私政策](https://www.netproxy.store/privacy)

### Windows 11 x64

从 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载 Windows x64 安装包。安装并打开 NetProxy，添加节点后即可启动代理。详见 [Windows 使用说明](https://github.com/NetProxy-Project/NetProxy/blob/main/src/manager/desktop/README.md)。

### Linux x64

Linux x64 根据发行版安装 `.deb` 或 `.rpm`，打开 NetProxy，添加节点后启动服务。详见[安装说明](https://www.netproxy.store/guide/installation)。

### Android

从 [Releases](https://github.com/NetProxy-Project/NetProxy/releases) 下载 `*_android_arm64.zip` 模块包，在 Magisk、KernelSU 或 APatch 中刷入。打开管理器，在“资源”中添加节点或订阅，再到“仪表盘”启动服务。详见[安装说明](https://www.netproxy.store/guide/installation)。

## 使用文档

| 内容 | 文档 |
|---|---|
| 安装与首次使用 | [安装说明](https://www.netproxy.store/guide/installation) · [快速开始](https://www.netproxy.store/guide/quick-start) |
| 节点、订阅与测速 | [节点与订阅](https://www.netproxy.store/guide/nodes-subscriptions) |
| 入站与网络设置 | [入站配置](https://www.netproxy.store/config/inbound) · [Wi-Fi 自动策略](https://www.netproxy.store/guide/wifi-policy) |
| 代理规则与配置 | [配置参考](https://www.netproxy.store/config/singbox) · [策略组](https://www.netproxy.store/config/policy-groups) |
| 故障排查 | [常见问题](https://www.netproxy.store/guide/faq) |

[更新日志](https://www.netproxy.store/changelog) · [隐私政策](https://www.netproxy.store/privacy)

## 奶屁伙伴

<p align="center">
  <a href="https://www.netproxy.store/mascot/dragon"><img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/mascots/dragon/base.svg" width="120" alt="奶屁龙" /></a>
  <a href="https://www.netproxy.store/mascot/niang"><img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/mascots/niang/stickers/16-leave-it.png" width="120" alt="奶屁娘" /></a>
</p>

奶屁龙是通路工坊的开路员，奶屁娘是工坊主人。看看[工坊故事](https://www.netproxy.store/mascot/)和[表情包](https://www.netproxy.store/mascot/stickers)。

## 源码结构

```text
VERSION                    全平台版本号
src/defaults/              默认配置与规则
src/packaging/             Android、Windows、Linux 安装包
src/netproxyd/              Go 后台服务
src/manager/shared/         多端共用的管理界面
src/manager/android/        Android 应用
src/manager/web/            Web 面板
src/manager/desktop/        Windows 与 Linux 应用
docs/                       使用文档站
tests/                      自动化测试
```

## 鸣谢

| 项目 | 用途 |
|------|------|
| [reF1nd/sing-box](https://github.com/reF1nd/sing-box) | sing-box 核心与 eBPF 上游 |

也感谢 [Proxylink](https://github.com/Fanju6/Proxylink)、[CHIZI-0618/sing-box](https://github.com/CHIZI-0618/sing-box)、[Xray-core](https://github.com/XTLS/Xray-core)、[AndroidTProxyShell](https://github.com/CHIZI-0618/AndroidTProxyShell)、[IPSET_LKM](https://github.com/TanakaLun/IPSET_LKM) 与 [KsuWebUIStandalone](https://github.com/KOWX712/KsuWebUIStandalone) 曾为早期版本提供核心能力或实现参考。

## 交流与贡献

- [Telegram 群组](https://t.me/NetProxy_Magisk)
- [提交 Issue](https://github.com/NetProxy-Project/NetProxy/issues)
- [提交 Pull Request](https://github.com/NetProxy-Project/NetProxy/pulls)

## 许可证

[GPL-3.0 License](https://github.com/NetProxy-Project/NetProxy/blob/main/LICENSE)

## Star

[![Star History Chart](https://star-history.dera.page/svg?repos=NetProxy-Project/NetProxy&type=date&legend=top-left)](https://star-history.dera.page/#NetProxy-Project/NetProxy&type=date&legend=top-left)
