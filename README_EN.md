<p align="center">
  <img src="docs/public/N.svg" alt="NetProxy Logo" width="120" />
</p>

<h1 align="center">NetProxy</h1>

<p align="center">
  <strong>Cross-platform transparent proxy powered by sing-box</strong><br>
  eBPF / TUN · Nodes & subscriptions · Per-app proxy · Network sharing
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
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">Download Module & Manager</a> ·
  <a href="https://www.netproxy.store/">Documentation</a> ·
  <a href="src/manager/">Manager Source</a> ·
  <a href="https://t.me/NetProxy_Magisk">Telegram</a>
</p>

<p align="center">
  <a href="README.md">中文</a> | English
</p>

---

## Overview

NetProxy supports Windows and Linux desktops with TUN. On rooted Android devices, it supports **Magisk, KernelSU, and APatch**. It uses sing-box to intercept traffic through eBPF or TUN + auto_redirect.

Manage everyday tasks with the bundled Android Manager. Nodes and subscriptions remain available for browsing and editing when the service is stopped.

## Screenshot

<div align="center">
  <img src="docs/public/Screenshot.jpg" width="60%" alt="NetProxy Android Manager screenshot" />
</div>

## Features

- **Transparent proxy**: Intercept TCP, UDP, and DNS through eBPF or TUN, with hotspot and USB tethering support.
- **Nodes and subscriptions**: Import node links, node text, Clash YAML, and sing-box JSON, with support for subscription filtering, custom request headers, usage information, and automatic updates.
- **Node selection and latency tests**: Set a default node while stopped. When running, switch nodes, test group latency, or use automatic selection.
- **Per-app proxy**: Configure blacklists and whitelists separately for each Android user, including cloned apps.
- **Network policies**: Rule, Proxy, Direct, and Rule (allow ads) modes, with automatic switching based on Wi-Fi names and the actual network used.
- **Configuration and diagnostics**: Edit sing-box configuration and local rules, view runtime configuration and logs, and export redacted diagnostic bundles.

## Installation and Getting Started

Official releases and nightly builds on all three platforms send pseudonymous device activity, feature settings and core reliability metrics by default. There is no opt-out. Review the [privacy policy](https://www.netproxy.store/privacy) before installing.

**Upgrading from V8 to V9 requires a clean install.** Back up your nodes and subscriptions, uninstall the old module and manager, then reboot your Android device before installing V9.

### Desktop

Download the Windows x64 MSI or the experimental Debian/Ubuntu amd64 DEB. Both include a system service, optional TUN auto-start, tray support and local web panel access. See [desktop setup](src/manager/desktop/README.md) for service management. The local API uses the public default key `NETPROXY` and allows any web origin. Set a unique key and restrict allowed origins, especially on shared devices.

### Android

Requires an `arm64-v8a` Android device with Magisk, KernelSU, or APatch. Traffic interception uses root privileges.

TUN is selected by default. Choose eBPF under **Settings → Inbound settings**. See [Installation and Upgrades](https://www.netproxy.store/guide/installation) for device requirements and installation options.

1. Download `NetProxy_<version>_<build>.zip` from [Releases](https://github.com/NetProxy-Project/NetProxy/releases). It includes the module and Android Manager.
2. Flash it in your root manager, choose how to retain data and whether to install the Android Manager, then wait for installation to finish.
3. Open the Android Manager to connect to the module automatically. Import nodes or add a subscription in **Resources**.
4. In **Proxies**, keep automatic selection or choose a default node. Start the service from **Dashboard**.

The service starts manually by default. Enable **Start on boot** in **Settings** for automatic startup. See [Quick Start](https://www.netproxy.store/guide/quick-start) for initial setup.

## Documentation

| Topic | Guide |
|---|---|
| Installation and initial setup | [Installation and Upgrades](https://www.netproxy.store/guide/installation) · [Quick Start](https://www.netproxy.store/guide/quick-start) |
| Nodes, subscriptions, and latency tests | [Nodes and Subscriptions](https://www.netproxy.store/guide/nodes-subscriptions) |
| Inbounds, per-app proxy, and network sharing | [Inbound Configuration](https://www.netproxy.store/config/inbound) · [eBPF](https://www.netproxy.store/config/ebpf) · [TUN](https://www.netproxy.store/config/tun) |
| Automatic network switching | [Wi-Fi Policies](https://www.netproxy.store/guide/wifi-policy) |
| Routing, DNS, and proxy groups | [Configuration Reference](https://www.netproxy.store/config/singbox) · [Proxy Groups](https://www.netproxy.store/config/policy-groups) |
| Troubleshooting and issue reports | [FAQ and Diagnostics](https://www.netproxy.store/guide/faq) |

[Changelog](https://www.netproxy.store/changelog) · [Privacy Policy](https://www.netproxy.store/privacy)

## Naipi Companions

<p align="center">
  <a href="https://www.netproxy.store/mascot/dragon"><img src="docs/public/mascots/dragon/base.svg" width="144" alt="Mint-green pixel-art Naipi Dragon" /></a>
  <a href="https://www.netproxy.store/mascot/niang"><img src="docs/public/mascots/niang/stickers/16-leave-it.png" width="144" alt="Naipi Niang with long hair and a blue bow: Leave it to me" /></a>
</p>

**Naipi Dragon (奶屁龙)**, the trailblazer of the Pathway Workshop. Loves digging tunnels and taking naps, and occasionally digs an exit straight into the cookie cupboard.

**Naipi Niang (奶屁娘)**, the owner of the Pathway Workshop. Particular and a little proud, she asks "Where are the logs?" while already handing you a warm drink.

[Workshop Stories](https://www.netproxy.store/mascot/) · [Stickers](https://www.netproxy.store/mascot/stickers) · [Supporters](https://www.netproxy.store/mascot/supporters)

## Source Layout

```text
VERSION                Shared project version
src/defaults/          Shared defaults, rules and initial catalog
src/packaging/android/ Android Root module
src/packaging/windows/ Windows x64 installer
src/packaging/linux/   Linux x64 DEB and systemd service
src/manager/desktop/   Windows / Linux desktop entry point
src/netproxyd/        Go daemon
src/netproxyd/android-platform/  Android platform DEX invoked by the module
src/manager/shared/   Shared manager UI, state, and API client
src/manager/android/  Android entry point and platform integration
src/manager/web/      Web entry point and browser integration
docs/                User documentation
tests/               Contract and regression tests
```

See the [Contributing Guide](CONTRIBUTING.md) for development and verification, [ARCHITECTURE.md](ARCHITECTURE.md) for architecture and cross-component contracts, and the [Manager README](src/manager/README.md) for manager builds.

## Acknowledgments

| Project | Role |
|------|------|
| [reF1nd/sing-box](https://github.com/reF1nd/sing-box) | Current proxy core |
| [SagerNet/sing-box](https://github.com/SagerNet/sing-box) | Upstream sing-box project |
| [Proxylink](https://github.com/Fanju6/Proxylink) | Original project behind NetProxy's internal node conversion support |
| [AsteriskNG](https://github.com/Asterisk4Magisk/AsteriskNG) | Android eBPF implementation reference |
| [v2rayNG](https://github.com/2dust/v2rayNG) | Node parsing reference |

Thanks also to [CHIZI-0618/sing-box](https://github.com/CHIZI-0618/sing-box), [Xray-core](https://github.com/XTLS/Xray-core), [AndroidTProxyShell](https://github.com/CHIZI-0618/AndroidTProxyShell), [IPSET_LKM](https://github.com/TanakaLun/IPSET_LKM), and [KsuWebUIStandalone](https://github.com/KOWX712/KsuWebUIStandalone) for powering or inspiring earlier versions.

## Community and Contributing

- [Telegram Group](https://t.me/NetProxy_Magisk)
- [Report an Issue](https://github.com/NetProxy-Project/NetProxy/issues)
- [Submit a Pull Request](https://github.com/NetProxy-Project/NetProxy/pulls)

## License

[GPL-3.0 License](LICENSE)

## Star

[![Star History Chart](https://star-history.dera.page/svg?repos=NetProxy-Project/NetProxy&type=date&legend=top-left)](https://star-history.dera.page/#NetProxy-Project/NetProxy&type=date&legend=top-left)
