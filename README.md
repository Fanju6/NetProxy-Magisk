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
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">下载安装包</a> ·
  <a href="https://www.netproxy.store/">使用文档</a> ·
  <a href="https://netproxy.store/panel/">在线管理面板</a> ·
  <a href="https://github.com/NetProxy-Project/NetProxy/tree/main/src/manager">管理器源码</a> ·
  <a href="https://t.me/NetProxy_Magisk">Telegram</a>
</p>

<p align="center">
  中文 | <a href="https://github.com/NetProxy-Project/NetProxy/blob/main/README_EN.md">English</a>
</p>

---

NetProxy 是基于 sing-box 的跨平台透明代理工具。通过本机管理器或 [Web 面板](https://netproxy.store/panel/) 切换节点、设置分流、查看流量。

## 下载与安装

从 [GitHub Releases](https://github.com/NetProxy-Project/NetProxy/releases/latest) 下载对应平台的安装包，内含管理器、后台服务和 sing-box。

| 平台 | 文件名后缀 | 安装方式 |
| --- | --- | --- |
| [Android](https://www.netproxy.store/guide/installation#android) | `_android_arm64.zip` | 用 Magisk、KernelSU 或 APatch 安装模块 |
| [Windows](https://www.netproxy.store/guide/installation#windows) | `_windows_x64.msi` | 运行安装程序，按提示授权 |
| [Linux](https://www.netproxy.store/guide/installation#linux) | `_linux_amd64.deb` / `_linux_amd64.rpm` | 用 apt 或 dnf 安装 |

官方正式版和测试版均启用[设备与活跃统计](https://www.netproxy.store/privacy)，不提供关闭开关。升级前请查看[更新与备份](https://www.netproxy.store/guide/maintenance)。

## 第一次使用

1. 打开 **资源**，添加订阅或将节点导入本地分组。
2. 打开 **代理**，保留 `Auto` 自动选择，或为 `Proxy` 指定节点。
3. 在 **仪表盘** 启动服务。访问一个网站，在 **请求** 里查看实际出站。

默认使用 TUN。管理地址为 `http://127.0.0.1:9090`，初始密钥为 `NETPROXY`。这是公开默认值；[跨设备管理](https://www.netproxy.store/config/http-api)前请先更换密钥，勿将管理端口暴露到公网。

## 界面预览

<div align="center">
  <img src="https://raw.githubusercontent.com/NetProxy-Project/NetProxy/main/docs/public/Screenshot.jpg" width="100%" alt="NetProxy 仪表盘、代理、资源和设置" />
</div>

## 常用文档

- [导入与测速](https://www.netproxy.store/guide/nodes-subscriptions) · [策略组](https://www.netproxy.store/config/policy-groups) · [请求与流量统计](https://www.netproxy.store/guide/activity)
- [应用代理与网络共享](https://www.netproxy.store/guide/transparent-proxy) · [Wi-Fi 自动切换](https://www.netproxy.store/guide/wifi-policy) · [路由与 DNS](https://www.netproxy.store/config/routing)
- [故障排查](https://www.netproxy.store/guide/faq) · [配置参考](https://www.netproxy.store/config/module) · [开发者 API](https://www.netproxy.store/api/) · [更新日志](https://www.netproxy.store/changelog)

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
