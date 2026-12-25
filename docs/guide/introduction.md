# 平台与功能

NetProxy 用 sing-box 接管设备流量。你可以让日常网站直连、指定域名走某个节点，或只让选中的应用使用代理。

**在需要接管流量的设备上安装 NetProxy。** 例如，要在电脑上管理手机的代理，只需在手机安装模块，在电脑打开 Web 面板。此时走代理的是手机，电脑的网络不会跟着改变。

## 选哪个版本

| 运行代理的设备 | 默认入站 | 其他能力 | 安装 |
| --- | --- | --- | --- |
| Android | TUN | eBPF、按用户选择应用、热点和 USB 共享接管 | [Root 模块](/guide/installation#android) |
| Windows | TUN | 按进程分流、搜索已保存的 Wi-Fi | [MSI](/guide/installation#windows) |
| Linux | TUN | 实验性 eBPF、按进程分流 | [DEB 或 RPM](/guide/installation#linux) |

本机管理器和 [Web 面板](https://netproxy.store/panel/) 都能管理节点、订阅、策略组和规则。可用的入站能力取决于**运行代理的设备**，而不是打开面板的浏览器。

## 从哪里开始

- **第一次使用**：[安装](/guide/installation) → [导入节点并验证连接](/guide/quick-start)。
- **已经在运行**：[查看请求](/guide/activity)，确认流量经过哪个节点，再调整[代理规则](/config/routing)。
- **准备跨设备管理**：先在目标设备上设置[管理地址与密钥](/config/http-api)。
- **开发自己的客户端**：从 [REST API 与实时事件](/api/) 开始，无需调用平台命令。
