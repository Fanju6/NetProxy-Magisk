#!/usr/bin/env sh
# 文件: .github/scripts/publish-nightly.sh
# 功能: 发布已验证的模块开发包，保留同一个 nightly Release
# 用法: publish-nightly.sh <模块包文件名> <发布说明>
# 依赖: Git、GitHub CLI、GITHUB_REPOSITORY、GITHUB_SHA、GH_TOKEN

set -eu

module="$1"
notes="$2"
test -s "$module"
test -s "$notes"

repo="${GITHUB_REPOSITORY:?}"
commit="${GITHUB_SHA:?}"
tag=nightly
ref="refs/tags/$tag"
title="nightly Pre-release"

# 参数: 创建或移动前观测到的 nightly 标签提交，空值表示标签不存在
# 返回: 标签已指向本次提交则返回 0，否则返回推送结果
update_nightly_tag() {
  if [ "$1" != "$commit" ]; then
    git push --force-with-lease="$ref:$1" origin "$commit:$ref"
  fi
}

if assets=$(gh api "repos/$repo/releases/tags/$tag" --jq '
  if .immutable or .draft or (.prerelease | not) then error("不是可更新的 nightly 预发布")
  else .assets[] | select(.state == "uploaded") | .name end' 2>&1); then
  remote=$(git ls-remote --refs origin "$ref")
  previous=$(printf '%s' "$remote" | cut -f1)
  # 新包上传失败时保留旧标签和旧包，不先删除 Release。
  if ! printf '%s\n' "$assets" | grep -Fxq "$module"; then
    gh release upload "$tag" "$module" --repo "$repo"
  fi
  update_nightly_tag "$previous"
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
  remote=$(git ls-remote --refs origin "$ref")
  update_nightly_tag "$(printf '%s' "$remote" | cut -f1)"
  gh release create "$tag" --verify-tag --prerelease --title "$title" --notes-file "$notes" --repo "$repo" "$module"
else
  printf '%s\n' "$assets" >&2
  exit 1
fi
