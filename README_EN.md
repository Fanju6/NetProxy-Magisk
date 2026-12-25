<p align="center">
  <img src="docs/public/N.svg" alt="NetProxy Logo" width="120" />
</p>

<h1 align="center">NetProxy</h1>

<p align="center">
  <strong>Cross-platform transparent proxy powered by sing-box</strong><br>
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
  <a href="https://github.com/NetProxy-Project/NetProxy/releases">Downloads</a> ·
  <a href="https://www.netproxy.store/">Documentation</a> ·
  <a href="https://netproxy.store/panel/">Web Panel</a> ·
  <a href="src/manager/">Manager Source</a> ·
  <a href="https://t.me/NetProxy_Magisk">Telegram</a>
</p>

<p align="center">
  <a href="README.md">中文</a> | English
</p>

---

NetProxy is a cross-platform transparent proxy powered by sing-box. Use the native app or the [Web panel](https://netproxy.store/panel/) to switch nodes, set routing rules, and monitor traffic.

## Install

Choose one package from [GitHub Releases](https://github.com/NetProxy-Project/NetProxy/releases/latest). It includes the manager, the background service, and sing-box.

| Platform | Filename suffix | Installation |
| --- | --- | --- |
| [Android](https://www.netproxy.store/guide/installation#android) | `_android_arm64.zip` | Install the module with Magisk, KernelSU, or APatch |
| [Windows](https://www.netproxy.store/guide/installation#windows) | `_windows_x64.msi` | Run the installer and approve elevation |
| [Linux](https://www.netproxy.store/guide/installation#linux) | `_linux_amd64.deb` / `_linux_amd64.rpm` | Install with apt or dnf |

Official stable and nightly builds include [device and activity telemetry](https://www.netproxy.store/privacy) with no opt-out. Read [Updates and backups](https://www.netproxy.store/guide/maintenance) before upgrading.

## First connection

1. Under **Resources**, add a subscription or import nodes into a local group.
2. Under **Proxy**, keep `Auto` or choose a node for `Proxy`.
3. Start the service on the **Dashboard**. Open a website and check its outbound under **Requests**.

TUN is the default. The management API listens on `http://127.0.0.1:9090` with the public default key `NETPROXY`. Change the key before [connecting from another device](https://www.netproxy.store/config/http-api). Keep this HTTP endpoint off the public internet.

## Screenshot

<div align="center">
  <img src="docs/public/Screenshot.jpg" width="100%" alt="NetProxy dashboard, proxy, resources, and settings" />
</div>

## Guides (Chinese)

- [Nodes and latency tests](https://www.netproxy.store/guide/nodes-subscriptions) · [Policy groups](https://www.netproxy.store/config/policy-groups) · [Requests and traffic](https://www.netproxy.store/guide/activity)
- [Per-app proxy and tethering](https://www.netproxy.store/guide/transparent-proxy) · [Wi-Fi policies](https://www.netproxy.store/guide/wifi-policy) · [Routing and DNS](https://www.netproxy.store/config/routing)
- [Troubleshooting](https://www.netproxy.store/guide/faq) · [Configuration](https://www.netproxy.store/config/module) · [Developer API](https://www.netproxy.store/api/) · [Changelog](https://www.netproxy.store/changelog)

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
src/packaging/windows/ Windows installer
src/packaging/linux/   Linux DEB, RPM and systemd service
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
| [reF1nd/sing-box](https://github.com/reF1nd/sing-box) | sing-box core and Android eBPF upstream |

Also thanks to [Proxylink](https://github.com/Fanju6/Proxylink), [CHIZI-0618/sing-box](https://github.com/CHIZI-0618/sing-box), [Xray-core](https://github.com/XTLS/Xray-core), [AndroidTProxyShell](https://github.com/CHIZI-0618/AndroidTProxyShell), [IPSET_LKM](https://github.com/TanakaLun/IPSET_LKM), and [KsuWebUIStandalone](https://github.com/KOWX712/KsuWebUIStandalone) for powering or inspiring earlier versions.

## Community and Contributing

- [Telegram Group](https://t.me/NetProxy_Magisk)
- [Report an Issue](https://github.com/NetProxy-Project/NetProxy/issues)
- [Submit a Pull Request](https://github.com/NetProxy-Project/NetProxy/pulls)

## License

[GPL-3.0 License](LICENSE)

## Star

[![Star History Chart](https://star-history.dera.page/svg?repos=NetProxy-Project/NetProxy&type=date&legend=top-left)](https://star-history.dera.page/#NetProxy-Project/NetProxy&type=date&legend=top-left)
