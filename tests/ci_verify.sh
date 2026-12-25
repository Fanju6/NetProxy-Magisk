#!/usr/bin/env sh
# 文件: tests/ci_verify.sh
# 功能: 构建原生组件并执行 Go、Shell 管理接口契约测试
# 用法: sh tests/ci_verify.sh
# 依赖: Go、Android NDK、Node.js、7z、POSIX sh、file、grep、sed、awk

set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
BUILD_DIR="${NETPROXY_CI_BUILD_DIR:-$ROOT/.agents/runs/ci-$$}"
NATIVE_DIR="$ROOT/src/netproxyd"
HOST_BIN="$BUILD_DIR/netproxyd"
if [ "$(go env GOOS)" = windows ]; then
  HOST_BIN="$HOST_BIN.exe"
fi

mkdir -p "$BUILD_DIR"

#######################################
# 构建主机测试程序与 Android arm64 产物
#######################################
build_binaries() {
  printf '%s\n' '开始构建 netproxyd'
  telemetry=$(node "$ROOT/.github/scripts/telemetry-flags.mjs")
  (
    cd "$NATIVE_DIR"
    if [ "${NETPROXY_VERIFY_API:-0}" = 1 ]; then
      node "$ROOT/docs/scripts/check-api.mjs" --go-all
    else
      go test ./...
    fi
    go vet ./...
    CGO_ENABLED=0 go build -trimpath -buildvcs=false -pgo=auto \
      -ldflags="-X main.target=android" -o "$HOST_BIN" ./cmd/netproxyd
    cc="$(node "$ROOT/.github/scripts/android-cc.mjs")"
    version="go$(awk '/^go / { sub(/\r$/, "", $2); print $2; exit }' go.mod)"
    GOTOOLCHAIN="$version" CC="$cc" CGO_ENABLED=1 GOOS=android GOARCH=arm64 go build \
      -trimpath -buildvcs=false -pgo=auto \
      -ldflags="-s -w -buildid= -X main.version=v$(cat "$ROOT/VERSION") -X main.build=$(git rev-list --count HEAD) $telemetry" \
      -o "$BUILD_DIR/netproxyd-android" \
      ./cmd/netproxyd
    info="$(go version -m "$BUILD_DIR/netproxyd-android")"
    printf '%s\n' "$info" | grep -Fq "$version"
    printf '%s\n' "$info" | grep -Fq 'CGO_ENABLED=1'
    printf '%s\n' "$info" | grep -Fq -- '-pgo=default.pgo'
    printf '%s\n' "$info" | grep -Fq 'github.com/reF1nd/sing-box'
    file "$BUILD_DIR/netproxyd-android" | grep -q 'ARM aarch64'
  )
}

#######################################
# 执行 Shell 契约测试
#######################################
run_shell_contracts() {
  printf '%s\n' '开始执行 Shell 契约测试'
  sh "$ROOT/tests/runtime_catalog_test.sh" "$HOST_BIN"
  sh "$ROOT/tests/module_scripts_test.sh"
  sh "$ROOT/tests/customize_hot_update_test.sh" "$HOST_BIN"
  sh "$ROOT/tests/module_packaging_test.sh"
  sh "$ROOT/tests/release_notes_test.sh"
  sh "$ROOT/tests/nightly_publish_test.sh"
}

build_binaries
run_shell_contracts
node --test "$ROOT"/.github/scripts/*.test.mjs
sh -n "$ROOT/tests/verify.sh"
sh "$ROOT/tests/verify.sh" --help >/dev/null
if sh "$ROOT/tests/verify.sh" invalid >/dev/null 2>&1; then
  printf '%s\n' '开发验证脚本不应接受未知范围' >&2
  exit 1
fi
printf '%s\n' 'Go 与 Shell 契约测试全部通过'
