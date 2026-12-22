#!/usr/bin/env sh
# 文件: tests/module_action_test.sh
# 功能: 在独立目录中验证模块操作桥接，不开启透明代理
# 用法: sh tests/module_action_test.sh <Linux netproxyd>
# 依赖: POSIX sh、node、curl

set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
WORKDIR="$(mktemp -d)"
export NETPROXY_HOME="$WORKDIR/module" NETPROXY_STATE_DIR="$WORKDIR/state"
DAEMON="$NETPROXY_HOME/bin/netproxyd"
CORE="$NETPROXY_HOME/bin/sing-box"
PID_FILE="$NETPROXY_STATE_DIR/daemon.pid"
CORE_PID=
trap 'if [ -n "$CORE_PID" ]; then kill "$CORE_PID" 2>/dev/null || true; fi; if [ -s "$PID_FILE" ]; then "$DAEMON" stop >/dev/null 2>&1 || true; fi; rm -rf "$WORKDIR"' EXIT
trap 'exit 1' HUP INT TERM

mkdir -p "$NETPROXY_HOME/bin" "$NETPROXY_HOME/config/singbox" "$NETPROXY_HOME/data/catalog"
cp "$1" "$DAEMON"
cp "$ROOT/src/packaging/android/action.sh" "$NETPROXY_HOME/"
cp "$ROOT/src/defaults/config/singbox/config.json" "$NETPROXY_HOME/config/singbox/"
cp "$ROOT/src/defaults/config/schema.json" "$NETPROXY_HOME/config/"
cp "$ROOT/src/defaults/inbound/android.json" "$NETPROXY_HOME/config/singbox/inbound.json"
PORT="$(node -e 'const s = require("node:net").createServer().listen(0, "127.0.0.1", () => { console.log(s.address().port); s.close() })')"
(umask 077; printf '{"auto_start":false,"api":{"listen":"127.0.0.1:%s","secret":"test-local-only","allow_origins":[]},"wifi":{"enabled":false,"mode":"blacklist","blacklist":[],"whitelist":[],"proxy_on_non_wifi":true}}\n' "$PORT" > "$NETPROXY_HOME/config/netproxy.json")

# 核心缺失时应真正请求启动、报告失败，并保留用于修复配置的宿主。
if sh "$NETPROXY_HOME/action.sh" > "$WORKDIR/cold" 2>&1; then exit 1; fi
grep -q '启动模块与核心' "$WORKDIR/cold"
grep -q 'sing-box' "$WORKDIR/cold"
HOST_PID="$(cat "$PID_FILE")"
[ "$(cat "$PID_FILE.ready")" = "$HOST_PID" ]
curl -fsS -H 'Authorization: Bearer test-local-only' "http://127.0.0.1:$PORT/api/v1/info" >/dev/null

# 宿主已在运行但核心未启动时，再次请求启动，不更换宿主。
if sh "$NETPROXY_HOME/action.sh" > "$WORKDIR/warm" 2>&1; then exit 1; fi
grep -q 'sing-box' "$WORKDIR/warm"
[ "$(cat "$PID_FILE")" = "$HOST_PID" ]

# 用可被 /proc 识别的无害进程模拟实际核心。即使没有 ready 状态，也应只停止核心。
cp "$(command -v sleep)" "$CORE"
"$CORE" 120 &
CORE_PID=$!
for _ in 1 2 3 4 5; do
  [ "$(readlink "/proc/$CORE_PID/exe")" != "$CORE" ] || break
  sleep 0.05
done
sh "$NETPROXY_HOME/action.sh" > "$WORKDIR/stop" 2>&1
grep -q '后台继续运行' "$WORKDIR/stop"
if kill -0 "$CORE_PID" 2>/dev/null; then exit 1; fi
wait "$CORE_PID" 2>/dev/null || true
CORE_PID=
[ "$(cat "$PID_FILE.ready")" = "$HOST_PID" ]
curl -fsS -H 'Authorization: Bearer test-local-only' "http://127.0.0.1:$PORT/api/v1/info" >/dev/null
printf '%s\n' '模块操作链路测试通过'
