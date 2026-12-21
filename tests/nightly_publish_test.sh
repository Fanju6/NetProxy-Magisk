#!/usr/bin/env sh
# 文件: tests/nightly_publish_test.sh
# 功能: 离线验证 nightly 发布顺序及失败保护
# 用法: sh tests/nightly_publish_test.sh
# 依赖: POSIX sh、mktemp、chmod、diff

set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
export PATH="$TMP:$PATH" GITHUB_REPOSITORY=example/netproxy GITHUB_SHA=new_commit
export CALLS="$TMP/calls"

cat > "$TMP/gh" <<'EOF'
#!/usr/bin/env sh
case "$1" in
  api)
    echo lookup >> "$CALLS"
    case "$SCENARIO" in
      missing) echo 'gh: Not Found (HTTP 404)' >&2; exit 1 ;;
      unavailable) echo 'gh: Server Error (HTTP 500)' >&2; exit 1 ;;
      immutable) echo '不是可更新的 nightly 预发布' >&2; exit 1 ;;
    esac
    printf '%s\n' NetProxy_v8.9.0_1192.zip other.zip
    if [ "$SCENARIO" = same_commit ]; then echo NetProxy_v8.9.0_1195.zip; fi
    ;;
  release)
    printf '%s\n' "$2:$3" >> "$CALLS"
    case "$2" in
      upload) test "$4" = NetProxy_v8.9.0_1195.zip && test "$5" = --clobber && test "$SCENARIO" != upload_failed ;;
      delete-asset) test "$4" = NetProxy_v8.9.0_1192.zip ;;
      edit) test "$SCENARIO" != edit_failed ;;
      create) test "$4" = --target && test "$5" = "$GITHUB_SHA" && test "$6" = --prerelease ;;
      *) exit 2 ;;
    esac
    ;;
  *) exit 2 ;;
esac
EOF

cat > "$TMP/git" <<'EOF'
#!/usr/bin/env sh
echo "意外调用 git: $*" >> "$CALLS"
exit 2
EOF

chmod +x "$TMP/gh" "$TMP/git"
cd "$TMP"
module=NetProxy_v8.9.0_1195.zip
echo fixture > "$module"
echo notes > notes.md

# 参数: 场景、预期退出码、预期执行记录
# 返回: 执行结果及顺序与预期相同则返回 0
check_publish() {
  scenario="$1"
  expected_code="$2"
  expected_calls="$3"
  : > "$CALLS"
  result=0
  SCENARIO="$scenario" sh "$ROOT/.github/scripts/publish-nightly.sh" "$module" notes.md || result=$?
  test "$result" -eq "$expected_code"
  printf '%s\n' "$expected_calls" > expected
  diff -u expected "$CALLS"
}

upload='lookup
upload:nightly'
finish='edit:nightly
delete-asset:nightly'

check_publish existing 0 "$upload
$finish"
check_publish same_commit 0 "$upload
$finish"
check_publish upload_failed 1 "$upload"
check_publish edit_failed 1 "$upload
edit:nightly"
check_publish unavailable 1 'lookup'
check_publish immutable 1 'lookup'
check_publish missing 0 'lookup
create:nightly'

printf '%s\n' 'nightly publish test passed'
