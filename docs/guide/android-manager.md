# Android 模块与磁贴

Root 框架负责运行模块，管理器 APK 只通过 HTTP 管理后台，不需要申请 Root。模块内核要求 Android 11+ arm64；管理器 APK 的最低安装版本为 Android 8.0。安装包与刷入方式见 [Android 安装](/guide/installation#android)。

## 模块已经安装，找不到管理器

查看模块安装输出。系统拒绝安装 APK 时，模块安装仍可完成。可从同一官方模块 ZIP 中提取 `NetProxy.apk` 手动安装，或在 KernelSU 中打开模块的 WebUI。

若系统提示签名冲突，先确认安装包来源。不同签名不能覆盖安装；卸载旧管理器会删除它的本地偏好和连接信息，不会删除后台的节点和订阅。

## 快速启停

- 在系统快捷设置中编辑磁贴，添加 NetProxy。点击磁贴可切换代理状态。
- Root 管理器的模块操作按钮也能切换代理；后台未运行时会先启动后台。
- 代理停止后仍能管理资源。要随系统启动代理，打开 **设置 → 服务与更新 → 开机自启**。

## 多用户与网络共享

同一应用在主用户、应用分身和工作资料中是不同条目，需按用户分别勾选。默认 TUN 不接管热点或 USB 共享设备；需要时按[网络共享](/guide/transparent-proxy#网络共享)配置。

## Google 联网兼容

模块启用时，Android 启动完成约一分钟后自动检查。安装或升级成功热激活后立即检查，不依赖管理器或代理自启。

- 红魔、努比亚和中兴：只移除厂商专用 `zte_fw_gms` 链中明确匹配主用户 Google Play 服务或商店的单应用拦截规则。
- ColorOS 16 和 17（一加、OPPO、realme，arm64）：检查 Google Play 服务、商店和 Google 配置更新器。仅处理主用户及已确认的应用分身（999），不处理工作资料。KernelSU 软重启或系统重新施加限制后，后台会再次检查，通常约一分钟内恢复。

只处理已识别的厂商自动限制，保留手动策略和 DNS 规则。Google 服务框架（GSF）可以与目标应用共享 UID，但不会单独处理；如果还有其他应用共用这个 UID，则跳过。

参考：[ColorOS-Google-Firewall-Fixer](https://github.com/CHIZI-0618/ColorOS-Google-Firewall-Fixer) · [红魔实机规则记录](https://zhuangzhuang.io/2026/07/23/1784773676389)
