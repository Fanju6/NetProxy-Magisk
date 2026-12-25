#!/usr/bin/env sh
# 文件: .github/scripts/publish-nightly.sh
# 功能: 发布已验证的 Android、Windows 与 Linux 开发包，保留同一个 nightly Release
# 用法: publish-nightly.sh <模块包文件名> <发布说明> <Windows 安装包> <Linux 安装包>
# 依赖: GitHub CLI、GITHUB_REPOSITORY、GITHUB_SHA、GH_TOKEN

set -eu

module="$1"
notes="$2"
windows="$3"
linux="$4"
base="${module%_android_arm64.zip}"
test "$base" != "$module"
test "$linux" = "${base}_linux_amd64.deb"
rpm="${linux%.deb}.rpm"
test -s "$rpm"
test -s "$linux"
test "$windows" = "${base}_windows_x64.msi"
test -s "$windows"
test -s "$module"
test -s "$notes"

repo="${GITHUB_REPOSITORY:?}"
commit="${GITHUB_SHA:?}"
tag=nightly
title="NetProxy 测试版"

# nightly 标签不移动；构建号以本次四个安装包的共同文件名为准。
printf '%s\n' "$base" | grep -Eq '^NetProxy_v[0-9]+\.[0-9]+\.[0-9]+(-[a-zA-Z0-9.-]+)?_[1-9][0-9]*$'
version="${base%_*}"
printf '{"version":"Module %s","versionCode":%s,"zipUrl":"https://github.com/%s/releases/download/nightly/%s","changelog":"https://github.com/%s/releases/tag/nightly"}\n' \
  "${version#NetProxy_}" "${base##*_}" "$repo" "$module" "$repo" > update.json

if assets=$(gh api "repos/$repo/releases/tags/$tag" --jq '
  if .immutable or .draft or (.prerelease | not) then error("不是可更新的 nightly 预发布")
  else .assets[] | select(.state == "uploaded") | .name end' 2>&1); then
  # nightly 标签只用作固定下载入口，不随构建推送；实际源码由发布说明标明。
  # 模块文件名按版本和提交计数生成，但同一次提交重试时可能与旧附件同名；必须覆盖，不能只更新说明。
  gh release upload "$tag" "$module" "$windows" "$linux" "$rpm" --clobber --repo "$repo"
  gh release upload "$tag" update.json --clobber --repo "$repo"
  gh release edit "$tag" --title "$title" --notes-file "$notes" --repo "$repo"

  # 保留其他资产，只移除由构建流程生成的旧模块 ZIP 与桌面安装包。
  while IFS= read -r asset; do
    if [ "$asset" != "$module" ] && [ "$asset" != "$windows" ] && [ "$asset" != "$linux" ] && [ "$asset" != "$rpm" ] && printf '%s\n' "$asset" | grep -Eq '^NetProxy_v[0-9]+\.[0-9]+\.[0-9]+(-[a-zA-Z0-9.-]+)?_[0-9]+((_android_arm64)?\.zip|_windows_x64\.msi|_linux_amd64\.(deb|rpm))$'; then
      gh release delete-asset "$tag" "$asset" --yes --repo "$repo"
    fi
  done <<EOF
$assets
EOF
elif printf '%s\n' "$assets" | grep -Eq '^gh: .*\(HTTP 404\)$'; then
  gh release create "$tag" --target "$commit" --prerelease --latest=false --title "$title" --notes-file "$notes" --repo "$repo" "$module" "$windows" "$linux" "$rpm" update.json
else
  printf '%s\n' "$assets" >&2
  exit 1
fi
