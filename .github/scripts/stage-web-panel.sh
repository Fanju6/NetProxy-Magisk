#!/usr/bin/env sh
# 文件: .github/scripts/stage-web-panel.sh
# 功能: 校验并复制 Web 生产产物，不分发调试 sourcemap。
# 用法: sh .github/scripts/stage-web-panel.sh <生产产物目录> <目标目录>
# 依赖: POSIX sh、cp、mkdir、grep

set -eu

test "$#" -eq 2
source_dir="${1%/}"
target_dir="$2"
test -s "$source_dir/index.html"
set -- "$source_dir"/netproxy.*.js
test "$#" -eq 1
test -s "$1"
grep -Fq "src=\"./${1##*/}\"" "$source_dir/index.html"
test -s "$source_dir/licenses/LICENSE"
test -s "$source_dir/licenses/NOTICE"
test -s "$source_dir/licenses/Scripta-LICENSE.txt"
test -d "$source_dir/composeResources"
for wasm in "$source_dir/"*.wasm; do
  test -s "$wasm"
done
test ! -e "$target_dir"
mkdir "$target_dir"
for entry in "$source_dir/"*; do
  case "$entry" in
    *.map) ;;
    *) cp -R "$entry" "$target_dir/" ;;
  esac
done
