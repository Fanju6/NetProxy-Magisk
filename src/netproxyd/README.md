# netproxyd

Android 模块、Windows 系统服务和 Linux systemd 服务共用的 Go 后台。它通过 [HTTP API](../../docs/api/index.md) 和 SSE 为原生管理器与 Web 面板提供服务。

- 管理 sing-box 启停、运行状态、请求和流量统计。
- 保存配置、校验候选内容，并用受管入站与资源生成运行时配置。
- 下载订阅、转换节点并维护 Provider；处理网络匹配和定时任务。

跨组件职责和状态边界见 [ARCHITECTURE.md](../../ARCHITECTURE.md)。初始代码源于 `Fanju6/Proxylink@4812c95` 的 NetProxy 分支，后续在本仓库维护。

## 运行边界

安装后由平台启动后台。`netproxyd stop` 关闭后台及内核，`netproxyd check` 离线校验配置。日常启停代理使用管理 API。桌面安装器使用 `install-preserve`，覆盖升级使用 `install-upgrade` 交接运行状态；Android 安装脚本使用 `install-stage-*` 和 `install-commit-stage`。安装命令不供管理器调用。

设备路径由 `internal/paths.Layout` 推导。校验和诊断使用后台私有 `tmp/`；配置恢复依赖 `data/transactions/config/`，不要手动删除。下文 PGO 采样的 ADB 传输目录仅为开发示例，不是守护进程的运行依赖。

## 验证

在本目录执行。Android 构建需要 Node.js 和 NDK r30（30.0.16248370），通过 `ANDROID_HOME` 定位 SDK 或用 `ANDROID_NDK_HOME` 指定 NDK 目录。

```sh
go test ./...
go vet ./...
cc="$(node ../../.github/scripts/android-cc.mjs)"
GOTOOLCHAIN=go1.27.5 CC="$cc" CGO_ENABLED=1 GOOS=android GOARCH=arm64 \
  go build -trimpath -buildvcs=false -pgo=auto -ldflags="-s -w -buildid=" ./cmd/netproxyd
```

正式构建会自动读取 `cmd/netproxyd/default.pgo`。该 profile 由真实 Android
设备上的只读工作负载生成，覆盖服务状态、节点快照和 Catalog 运行时投影；更新
profile 时使用 `internal/pgoworkload`，不得把订阅、节点或设备数据写入仓库。

```sh
cc="$(node ../../.github/scripts/android-cc.mjs)"
GOTOOLCHAIN=go1.27.5 CC="$cc" CGO_ENABLED=1 GOOS=android GOARCH=arm64 go test -c -trimpath \
  -o netproxy-pgo-bench ./internal/pgoworkload
adb push netproxy-pgo-bench /data/local/tmp/
adb shell su -c 'NETPROXY_PGO_HOME=/data/adb/netproxy \
  /data/local/tmp/netproxy-pgo-bench -test.run=^$ \
  -test.bench=^BenchmarkAndroidPGO$ -test.benchtime=10s \
  -test.cpuprofile=/data/local/tmp/default.pgo'
adb pull /data/local/tmp/default.pgo cmd/netproxyd/default.pgo
```

只有真实热点发生明显变化时才重新采样；更新后必须重新对比 `-pgo=off` 和
`-pgo=auto` 的 Android arm64 产物。

依赖的 reF1nd sing-box 版本必须与模块内核同步更新。
