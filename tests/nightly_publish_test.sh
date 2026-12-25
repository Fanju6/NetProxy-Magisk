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
    printf '%s\n' NetProxy_v8.9.0_1192.zip NetProxy_v9.0.0_1193_android_arm64.zip NetProxy_v9.0.0-alpha.1_1192_windows_x64.msi NetProxy_v9.0.0-alpha.5_1192_linux_amd64.deb NetProxy_v9.0.0-alpha.5_1192_linux_amd64.rpm other.rpm other.zip other.msi other.deb
    if [ "$SCENARIO" = same_commit ]; then printf '%s\n' NetProxy_v8.9.0_1195_android_arm64.zip NetProxy_v8.9.0_1195_windows_x64.msi NetProxy_v8.9.0_1195_linux_amd64.deb NetProxy_v8.9.0_1195_linux_amd64.rpm; fi
    ;;
  release)
    if [ "$2" = upload ] && [ "$4" = update.json ]; then
      echo manifest >> "$CALLS"
      test "$5" = --clobber && test "$SCENARIO" != manifest_failed
      exit $?
    fi
    printf '%s\n' "$2:$3" >> "$CALLS"
    case "$2" in
      upload) test "$4" = NetProxy_v8.9.0_1195_android_arm64.zip && test "$5" = NetProxy_v8.9.0_1195_windows_x64.msi && test "$6" = NetProxy_v8.9.0_1195_linux_amd64.deb && test "$7" = NetProxy_v8.9.0_1195_linux_amd64.rpm && test "$8" = --clobber && test "$SCENARIO" != upload_failed ;;
      delete-asset) test "$4" = NetProxy_v8.9.0_1192.zip || test "$4" = NetProxy_v9.0.0_1193_android_arm64.zip || test "$4" = NetProxy_v9.0.0-alpha.1_1192_windows_x64.msi || test "$4" = NetProxy_v9.0.0-alpha.5_1192_linux_amd64.deb || test "$4" = NetProxy_v9.0.0-alpha.5_1192_linux_amd64.rpm ;;
      edit) test "$SCENARIO" != edit_failed ;;
      create) test "$4" = --target && test "$5" = "$GITHUB_SHA" && test "$6" = --prerelease && test "${14}" = NetProxy_v8.9.0_1195_android_arm64.zip && test "${15}" = NetProxy_v8.9.0_1195_windows_x64.msi && test "${16}" = NetProxy_v8.9.0_1195_linux_amd64.deb && test "${17}" = NetProxy_v8.9.0_1195_linux_amd64.rpm && test "${18}" = update.json ;;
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
module=NetProxy_v8.9.0_1195_android_arm64.zip
windows=NetProxy_v8.9.0_1195_windows_x64.msi
linux=NetProxy_v8.9.0_1195_linux_amd64.deb
echo fixture > "$linux"
echo fixture > "${linux%.deb}.rpm"
echo fixture > "$windows"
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
  SCENARIO="$scenario" sh "$ROOT/.github/scripts/publish-nightly.sh" "$module" notes.md "$windows" "$linux" || result=$?
  test "$result" -eq "$expected_code"
  printf '%s\n' "$expected_calls" > expected
  diff -u expected "$CALLS"
  grep -Fq '"version":"Module v8.9.0","versionCode":1195,"zipUrl":"https://github.com/example/netproxy/releases/download/nightly/NetProxy_v8.9.0_1195_android_arm64.zip"' update.json
}

upload='lookup
upload:nightly'
finish='manifest
edit:nightly
delete-asset:nightly
delete-asset:nightly
delete-asset:nightly
delete-asset:nightly
delete-asset:nightly'

check_publish existing 0 "$upload
$finish"
check_publish same_commit 0 "$upload
$finish"
check_publish upload_failed 1 "$upload"
check_publish manifest_failed 1 "$upload
manifest"
check_publish edit_failed 1 "$upload
manifest
edit:nightly"
check_publish unavailable 1 'lookup'
check_publish immutable 1 'lookup'
check_publish missing 0 'lookup
create:nightly'

printf '%s\n' 'nightly publish test passed'
