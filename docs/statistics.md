---
title: 设备统计
description: NetProxy 设备活跃、系统分布、核心稳定性与功能使用统计。
aside: false
pageClass: statistics-page
---

# 设备统计

按运行 NetProxy 后台的设备去重，不代表用户人数。首行按北京时间统计，其余图表默认展示近 30 天。离线上报最多可能延迟 7 天。

<div class="statistics-platforms"><span>Android</span><span>Windows</span><span>Linux</span></div>

- **活跃设备**：包含 V8 的 Android 记录和 V9 的三端记录。设备升级后，版本分布只计所选时段内最后使用的版本。
- **核心稳定性**：从 V9 开始统计。成功率按启动次数计算，耗时仅统计成功的启动。旧版只有失败阶段，原因显示为“未上报”。非计划退出不一定是崩溃。
- **功能使用**：按设备最后一次 V9 活跃记录统计。三端均统计开机自启和应用代理，旧版缺失的开关不计入开启或关闭。共享网络仅统计使用 eBPF 的 Android 设备。

[独立查看仪表盘](https://us.posthog.com/embedded/O53VZa49pZDWV1hpGWOrQvgWPw81cA) · [统计与隐私](/privacy#设备与活跃统计)

<iframe
  class="statistics-dashboard"
  title="NetProxy 设备统计仪表盘"
  src="https://us.posthog.com/embedded/O53VZa49pZDWV1hpGWOrQvgWPw81cA"
  width="100%"
  height="800"
  loading="lazy"
  referrerpolicy="no-referrer"
  allowfullscreen
  sandbox="allow-scripts allow-same-origin allow-popups"
></iframe>
