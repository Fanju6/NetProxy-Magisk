#!/usr/bin/env sh
# 文件: .github/scripts/publish-nightly.sh
# 功能: 发布已验证的模块开发包，保留同一个 nightly Release
# 用法: publish-nightly.sh <模块包文件名> <发布说明>
# 依赖: GitHub CLI、GITHUB_REPOSITORY、GITHUB_SHA、GH_TOKEN

set -eu

module="$1"
notes="$2"
test -s "$module"
test -s "$notes"

repo="${GITHUB_REPOSITORY:?}"
commit="${GITHUB_SHA:?}"
tag=nightly
title="NetProxy 测试版"

if assets=$(gh api "repos/$repo/releases/tags/$tag" --jq '
  if .immutable or .draft or (.prerelease | not) then error("不是可更新的 nightly 预发布")
  else .assets[] | select(.state == "uploaded") | .name end' 2>&1); then
  # nightly 标签只用作固定下载入口，不随构建推送；实际源码由发布说明标明。
  if ! printf '%s\n' "$assets" | grep -Fxq "$module"; then
    gh release upload "$tag" "$module" --repo "$repo"
  fi
  gh release edit "$tag" --title "$title" --notes-file "$notes" --repo "$repo"

  # 保留其他资产，只移除由构建流程生成的旧模块 ZIP。
  while IFS= read -r asset; do
    if [ "$asset" != "$module" ] && printf '%s\n' "$asset" | grep -Eq '^NetProxy_v[^/]+_[0-9]+\.zip$'; then
      gh release delete-asset "$tag" "$asset" --yes --repo "$repo"
    fi
  done <<EOF
$assets
EOF
elif printf '%s\n' "$assets" | grep -Eq '^gh: .*\(HTTP 404\)$'; then
  gh release create "$tag" --target "$commit" --prerelease --latest=false --title "$title" --notes-file "$notes" --repo "$repo" "$module"
else
  printf '%s\n' "$assets" >&2
  exit 1
fi
