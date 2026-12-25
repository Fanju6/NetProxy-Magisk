#!/usr/bin/env sh
# 文件: .github/scripts/build-metadata.sh
# 功能: 从当前提交生成模块与管理器共用的构建元信息
# 用法: 在仓库根目录执行 sh .github/scripts/build-metadata.sh
# 依赖: POSIX sh、git、sed、tr、cut

set -eu

test "$(git rev-parse --is-shallow-repository)" = false
COMMIT_COUNT="$(git rev-list --count HEAD)"
VERSION="v$(tr -d '\r\n' < VERSION)"
printf '%s\n' "$VERSION" | grep -Eq '^v[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.-]+)?$'
SHORT_SHA="$(git rev-parse HEAD | cut -c1-7)"

printf 'version=%s\nmanager_version=%s\nshort_sha=%s\ncommit_count=%s\n' \
  "$VERSION" "${VERSION#v}" "$SHORT_SHA" "$COMMIT_COUNT"
printf 'module_name=NetProxy_%s_%s_android_arm64.zip\n' "$VERSION" "$COMMIT_COUNT"
