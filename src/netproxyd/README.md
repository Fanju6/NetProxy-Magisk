# netproxyd

`netproxyd` 是唯一 Go 宿主，统一提供本机 HTTP、调度和生命周期管理。

跨组件职责、Catalog/Provider 状态和公开接口边界见仓库根目录的 [ARCHITECTURE.md](../../ARCHITECTURE.md)。

初始代码从 `Fanju6/Proxylink@4812c95` 的 NetProxy 专属分支迁入，并包含迁移时尚未提交的 Service API 快照能力；后续只在本仓库维护。公共 Proxylink 继续保留通用转换工具定位。

它负责以下需要类型化配置、HTTP 或 Protobuf 的能力：

- 将节点链接、文件和订阅转换为 sing-box Provider；
- 校验、检查和原子修改 Provider；
- 下载订阅并解析 HTTP 元数据；
- 调用 reF1nd sing-box Service API。

直接运行 `bin/netproxyd`；`stop` 关闭整个模块，`check` 只校验。日常启停代理通过 HTTP 接口完成。平台安装器专用的 `install-preserve`、`install-nodes` 和 `install-fresh` 由 MSI、debconf 调用；Android 安装脚本使用 `install-stage-*` 与 `install-commit-stage` 准备并晋升候选数据。这些命令不供管理器使用。

设备路径由 `internal/paths.Layout` 推导。校验和诊断使用模块私有 `tmp/`；配置恢复依赖 `data/transactions/config/`，不要手动删除。下文 PGO 采样的 ADB 传输目录仅为开发示例，不是守护进程的运行依赖。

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
