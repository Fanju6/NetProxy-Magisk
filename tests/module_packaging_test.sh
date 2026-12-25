#!/usr/bin/env sh
# 文件: tests/module_packaging_test.sh
# 功能: 验证唯一模块包的 APK、压缩方法以及构建、发布契约。
# 用法: sh tests/module_packaging_test.sh
# 依赖: POSIX sh、7z、git、grep、sed、tr、cut、cmp、cp、mktemp

set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
BUILD_ACTION="$ROOT/.github/actions/build-module/action.yml"
ANDROID_ACTION="$ROOT/.github/actions/build-manager/action.yml"
WEB_ACTION="$ROOT/.github/actions/build-web/action.yml"
METADATA_SCRIPT="$ROOT/.github/scripts/build-metadata.sh"
RELEASE_WORKFLOW="$ROOT/.github/workflows/release.yml"
CI_WORKFLOW="$ROOT/.github/workflows/ci.yml"
SHARED_WORKFLOW="$ROOT/.github/workflows/build-module.yml"
VERIFY_SCRIPT="$ROOT/tests/ci_verify.sh"
DEVELOPER_VERIFY_SCRIPT="$ROOT/tests/verify.sh"
PR_VERIFY_WORKFLOW="$ROOT/.github/workflows/verify.yml"
DOCS_WORKFLOW="$ROOT/.github/workflows/docs.yml"

assert_contains() {
  grep -Fq -- "$2" "$1" || {
    printf '缺少发行契约: %s\n' "$2" >&2
    return 1
  }
}

assert_not_contains() {
  if grep -Eq -- "$2" "$1"; then
    printf '发现已废弃的发行命名: %s\n' "$2" >&2
    return 1
  fi
}

assert_contains "$BUILD_ACTION" 'sh .github/scripts/build-metadata.sh'
assert_contains "$ANDROID_ACTION" 'sh .github/scripts/build-metadata.sh'
assert_contains "$BUILD_ACTION" 'sh .github/scripts/package-module.sh'
assert_contains "$ROOT/.github/scripts/package-module.sh" '7z a -tzip -mm=XZ:d=64m -mx=9'
assert_contains "$BUILD_ACTION" 'sh tests/ci_verify.sh'
assert_contains "$BUILD_ACTION" 'install -m 0755 "$NETPROXY_CI_BUILD_DIR/netproxyd-android" src/packaging/android/bin/netproxyd'
assert_contains "$BUILD_ACTION" 'node .github/scripts/build-core.mjs android src/packaging/android/bin/sing-box'
assert_contains "$ROOT/src/packaging/windows/package.ps1" 'build-core.mjs'
assert_contains "$ROOT/src/packaging/linux/package.sh" 'build-core.mjs'
assert_not_contains "$BUILD_ACTION" 'gradlew|setup-java|setup-gradle|keytool'
assert_contains "$ANDROID_ACTION" 'set -- :android:assembleRelease :android-platform:assembleDex'
assert_contains "$ANDROID_ACTION" 'set -- "$@" :android:testDebugUnitTest :shared:testAndroidHostTest :android:lintDebug'
assert_contains "$ANDROID_ACTION" 'set -- "$@" :web:wasmJsBrowserDistribution'
assert_contains "$ANDROID_ACTION" './gradlew "$@" --build-cache --parallel --no-daemon'
assert_contains "$ANDROID_ACTION" '-PnetproxyManagerCi=true'
assert_contains "$ANDROID_ACTION" 'printf '\''%s'\'' "$SIGNING_KEYSTORE_BASE64" | base64 --decode > "$KEYSTORE"'
assert_contains "$ANDROID_ACTION" '--ks-key-alias "$SIGNING_KEY_ALIAS"'
assert_contains "$ANDROID_ACTION" '--ks-pass env:SIGNING_STORE_PASSWORD'
assert_contains "$ANDROID_ACTION" '--key-pass env:SIGNING_KEY_PASSWORD'
assert_contains "$ANDROID_ACTION" 'versionName='\''${MANAGER_VERSION}-ci.${BUILD_ID}'\'''
assert_contains "$ANDROID_ACTION" '--v4-signing-enabled false'
assert_contains "$ANDROID_ACTION" 'apksigner" verify --verbose'
assert_contains "$ANDROID_ACTION" 'install -D -m 0644 "$SIGNED_APK" src/packaging/android/NetProxy.apk'
assert_contains "$ROOT/src/manager/android/build.gradle.kts" 'versionName = if (ciManagerBuild)'
assert_contains "$ROOT/.gitignore" 'src/packaging/android/NetProxy.apk'
assert_contains "$VERIFY_SCRIPT" './cmd/netproxyd'
assert_contains "$DEVELOPER_VERIFY_SCRIPT" 'quick|android|docs|full'
assert_contains "$PR_VERIFY_WORKFLOW" 'pull_request:'
assert_contains "$BUILD_ACTION" 'sh tests/verify.sh quick'
assert_contains "$BUILD_ACTION" 'NETPROXY_VERIFY_API=1'
assert_contains "$ROOT/tests/ci_verify.sh" 'check-api.mjs" --go-all'
assert_contains "$CI_WORKFLOW" 'test -s "${LINUX_NAME%.deb}.rpm"'
assert_contains "$RELEASE_WORKFLOW" 'test -s "$RPM_NAME"'
assert_contains "$PR_VERIFY_WORKFLOW" "verify-only: 'true'"
assert_contains "$PR_VERIFY_WORKFLOW" 'uses: ./.github/actions/build-web'
assert_contains "$PR_VERIFY_WORKFLOW" "build-manager: 'false'"
assert_contains "$PR_VERIFY_WORKFLOW" "assemble-debug: 'true'"
assert_contains "$BUILD_ACTION" "hashFiles('src/netproxyd/go.sum')"
assert_not_contains "$PR_VERIFY_WORKFLOW" 'ANDROID_KEYSTORE_BASE64'
assert_not_contains "$PR_VERIFY_WORKFLOW" 'TG_BOT_TOKEN'
assert_contains "$VERIFY_SCRIPT" '-ldflags="-s -w -buildid='
for script in "$VERIFY_SCRIPT" "$ROOT/src/packaging/linux/package.sh" "$ROOT/src/packaging/windows/package.ps1"; do
  assert_contains "$script" 'telemetry-flags.mjs'
  assert_contains "$script" 'main.build='
  assert_contains "$script" ' $telemetry"'
done
for target in linux windows; do
  assert_contains "$ROOT/.github/workflows/build-$target.yml" 'vars.POSTHOG_PROJECT_TOKEN'
  assert_contains "$ROOT/.github/workflows/build-$target.yml" 'vars.POSTHOG_HOST'
done
assert_contains "$BUILD_ACTION" "NETPROXY_TELEMETRY_REQUIRED: '1'"
assert_contains "$BUILD_ACTION" 'POSTHOG_PROJECT_TOKEN: ${{ inputs.posthog-project-token }}'
assert_contains "$BUILD_ACTION" 'POSTHOG_HOST: ${{ inputs.posthog-host }}'
assert_contains "$SHARED_WORKFLOW" 'posthog-project-token: ${{ vars.POSTHOG_PROJECT_TOKEN }}'
assert_contains "$SHARED_WORKFLOW" 'posthog-host: ${{ vars.POSTHOG_HOST }}'
assert_not_contains "$BUILD_ACTION" '\$\{\{[[:space:]]*vars\.'
assert_not_contains "$BUILD_ACTION" 'full_name|lite_name|_lite'
assert_not_contains "$BUILD_ACTION" 'netproxy-native|cmd/netproxy-native'
[ ! -e "$ROOT/src/packaging/android/bin/netproxy-native" ] || {
  printf '%s\n' '模块目录仍包含已删除的 netproxy-native' >&2
  exit 1
}
[ ! -e "$ROOT/src/packaging/android/webroot" ] || {
  printf '%s\n' 'WebUI 应在汇合任务追加，不应放在模块源码目录' >&2
  exit 1
}
assert_not_contains "$ROOT/src/packaging/android/module.prop" 'webuiIcon'
assert_not_contains "$ROOT/src/defaults/config/singbox/config.json" '"dashboard"|"external_ui_'
assert_not_contains "$ROOT/.github/resources.json" 'sing-box-dashboard'
! grep -q '"external_ui"' "$ROOT/src/defaults/config/singbox/config.json" || {
  printf '%s\n' '默认配置仍声明已删除的外部 UI' >&2
  exit 1
}
! grep -q '"githubRelease"' "$ROOT/.github/resources.json" || {
  printf '%s\n' '资源清单仍包含已删除的 GitHub Release 面板来源' >&2
  exit 1
}

assert_contains "$RELEASE_WORKFLOW" 'MODULE_NAME: ${{ needs.build.outputs.module_name }}'
assert_contains "$RELEASE_WORKFLOW" '${{ env.MODULE_NAME }}'
assert_contains "$RELEASE_WORKFLOW" 'needs: preflight'
assert_contains "$RELEASE_WORKFLOW" 'needs: [preflight, build]'
assert_contains "$RELEASE_WORKFLOW" 'release-preflight.mjs'
assert_contains "$RELEASE_WORKFLOW" '发布工作流只能从已有的 v<版本号> tag 运行。'
assert_contains "$RELEASE_WORKFLOW" 'update.json'
assert_contains "$RELEASE_WORKFLOW" 'releases/download/${TAG}/${MODULE_NAME}'
assert_contains "$RELEASE_WORKFLOW" 'extract-release-notes.mjs'
assert_contains "$RELEASE_WORKFLOW" 'body_path: ${{ runner.temp }}/release-notes.md'
assert_contains "$RELEASE_WORKFLOW" '>查看更新日志并下载</a>'
assert_contains "$RELEASE_WORKFLOW" '${{ env.MODULE_NAME }}">下载 Android ARM64 安装包（ZIP）</a>'
assert_contains "$RELEASE_WORKFLOW" '${{ env.WINDOWS_NAME }}">下载 Windows x64 安装包（MSI）</a>'
assert_contains "$RELEASE_WORKFLOW" '${{ env.LINUX_NAME }}">下载 Linux x64 安装包（DEB）</a>'
assert_contains "$RELEASE_WORKFLOW" '${{ env.RPM_NAME }}">下载 Linux x64 安装包（RPM）</a>'
assert_contains "$RELEASE_WORKFLOW" 'prepare-kernelsu.mjs check "$TAG" "$MODULE_NAME" "$COMMIT_COUNT"'
assert_not_contains "$RELEASE_WORKFLOW" 'sync-kernelsu|actions: write|DIST_REPO_TOKEN|publish-kernelsu|module-release@'
[ ! -e "$ROOT/netproxy.json" ]
[ ! -e "$ROOT/.github/workflows/sync-kernelsu.yml" ]
assert_contains "$ROOT/module.yaml" 'id: netproxy'
assert_contains "$ROOT/module.yaml" 'starsRepository: NetProxy-Project/NetProxy'
assert_not_contains "$RELEASE_WORKFLOW" 'body_path:[[:space:]]*docs/changelog\.md'
assert_not_contains "$RELEASE_WORKFLOW" 'full_name|lite_name|FULL_NAME|LITE_NAME'

assert_contains "$SHARED_WORKFLOW" '${{ steps.pack.outputs.module_name }}'
assert_contains "$SHARED_WORKFLOW" 'needs: [module, android, web]'
assert_contains "$SHARED_WORKFLOW" 'sh .github/scripts/complete-module.sh "$MODULE_NAME"'
assert_contains "$SHARED_WORKFLOW" 'artifacts/netproxyd/android-platform/build/dex/classes.dex'
assert_contains "$SHARED_WORKFLOW" 'name: web-panel'
assert_not_contains "$SHARED_WORKFLOW" 'artifacts/manager/web/'
assert_contains "$SHARED_WORKFLOW" 'src/netproxyd/android-platform'
assert_contains "$PR_VERIFY_WORKFLOW" 'src/netproxyd/android-platform'
assert_contains "$SHARED_WORKFLOW" 'uses: ./.github/actions/build-web'
assert_contains "$WEB_ACTION" "build-web: 'true'"
assert_contains "$WEB_ACTION" 'src/manager/web/build/dist/wasmJs/productionExecutable web-panel'
assert_contains "$CI_WORKFLOW" 'uses: ./.github/workflows/docs.yml'
assert_contains "$DOCS_WORKFLOW" 'name: web-panel'
assert_contains "$DOCS_WORKFLOW" 'if: ${{ !inputs.use-panel-artifact }}'
assert_contains "$DOCS_WORKFLOW" 'stage-web-panel.sh web-panel docs/.vitepress/dist/panel'
assert_not_contains "$DOCS_WORKFLOW" '^  push:'
assert_not_contains "$WEB_ACTION" 'restore-keys:|signing-keystore|ANDROID_KEYSTORE'
assert_contains "$SHARED_WORKFLOW" 'uses: ./.github/workflows/build-windows.yml'
assert_contains "$SHARED_WORKFLOW" 'uses: ./.github/workflows/build-linux.yml'
assert_contains "$PR_VERIFY_WORKFLOW" 'uses: ./.github/workflows/build-windows.yml'
assert_contains "$PR_VERIFY_WORKFLOW" 'uses: ./.github/workflows/build-linux.yml'
assert_contains "$RELEASE_WORKFLOW" '${{ env.WINDOWS_NAME }}'
assert_contains "$RELEASE_WORKFLOW" '${{ env.LINUX_NAME }}'
assert_contains "$SHARED_WORKFLOW" 'name: module-content'
assert_contains "$SHARED_WORKFLOW" 'name: manager-binaries'
assert_contains "$SHARED_WORKFLOW" 'name: module-package'
assert_contains "$CI_WORKFLOW" 'needs: build'
assert_contains "$CI_WORKFLOW" "needs.build.result == 'success'"
assert_contains "$CI_WORKFLOW" "verify-android: \${{ needs.changes.outputs.android == 'true' }}"
assert_contains "$CI_WORKFLOW" 'MODULE_NAME: ${{ needs.build.outputs.module_name }}'
assert_contains "$SHARED_WORKFLOW" 'compression-level: 0'
assert_contains "$SHARED_WORKFLOW" '            src/defaults/config/singbox'
assert_contains "$CI_WORKFLOW" 'sh .github/scripts/publish-nightly.sh "$MODULE_NAME" "$notes_file" "$WINDOWS_NAME" "$LINUX_NAME"'
assert_contains "$CI_WORKFLOW" 'git log -1 --format=%s "$GITHUB_SHA" | jq -Rr'
assert_contains "$CI_WORKFLOW" 'compare/${base_tag}...${GITHUB_SHA}'
assert_not_contains "$CI_WORKFLOW" 'compare/.*\.\.\.nightly|持续集成构建成功'
assert_contains "$CI_WORKFLOW" '<b>测试版构建成功</b>'
assert_contains "$CI_WORKFLOW" 'parse-mode: html'
assert_contains "$CI_WORKFLOW" 'disable-web-page-preview: true'
assert_contains "$CI_WORKFLOW" '<b>测试版构建或发布失败</b>'
for label in 下载开发包 提交记录 构建日志; do
  expected=2
  [ "$label" != 下载开发包 ] || expected=1
  test "$(grep -Ec "^[[:space:]]+<a href=\"[^\"]+\">$label</a>$" "$CI_WORKFLOW")" -eq "$expected"
done
assert_contains "$RELEASE_WORKFLOW" '<b>${{ github.ref_name }} 正式发布</b>'
sed -n '/      - name: Telegram 构建成功通知/,/        with:/p' "$CI_WORKFLOW" |
  grep -Fq 'continue-on-error: true' || {
    printf '%s\n' 'Telegram 通知失败不得改变已成功的构建与发布结果' >&2
    exit 1
  }
if sed -n '/      - name: 发布 Pre-release 到 GitHub Release/,/      - name: Telegram 构建成功通知/p' "$CI_WORKFLOW" |
    grep -Fq 'continue-on-error:'; then
  printf '%s\n' '开发包发布失败必须阻止 CI 成功' >&2
  exit 1
fi
assert_not_contains "$CI_WORKFLOW" 'github.event.head_commit.message'
assert_not_contains "$CI_WORKFLOW" 'full_name|lite_name'
for workflow in "$CI_WORKFLOW" "$RELEASE_WORKFLOW"; do
  assert_contains "$workflow" 'uses: ./.github/workflows/build-module.yml'
  assert_contains "$workflow" "pattern: '{module,windows,linux}-package'"
  assert_contains "$workflow" 'merge-multiple: true'
  assert_contains "$workflow" 'test -s "$MODULE_NAME"'
  assert_contains "$workflow" 'test -s "$WINDOWS_NAME"'
  assert_contains "$workflow" 'test -s "$LINUX_NAME"'
  for secret in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
    assert_contains "$workflow" "$secret: \${{ secrets.$secret }}"
    assert_contains "$SHARED_WORKFLOW" "\${{ secrets.$secret }}"
  done
done
assert_contains "$SHARED_WORKFLOW" "build-manager: 'true'"
assert_contains "$SHARED_WORKFLOW" 'verify: ${{ inputs.verify-android }}'
assert_contains "$SHARED_WORKFLOW" 'overwrite: true'

TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT HUP INT TERM
(
  cd "$ROOT"
  sh "$METADATA_SCRIPT"
) > "$TEMP/metadata"
version="v$(tr -d '\r\n' < "$ROOT/VERSION")"
commit_count="$(git -C "$ROOT" rev-list --count HEAD)"
short_sha="$(git -C "$ROOT" rev-parse HEAD | cut -c1-7)"
assert_contains "$TEMP/metadata" "module_name=NetProxy_${version}_${commit_count}_android_arm64.zip"
assert_contains "$TEMP/metadata" "manager_version=${version#v}"
assert_contains "$TEMP/metadata" "short_sha=$short_sha"
assert_contains "$TEMP/metadata" "commit_count=$commit_count"
mkdir -p "$TEMP/module/defaults/config/singbox" "$TEMP/module/defaults/inbound" "$TEMP/module/bin"
printf 'id=netproxy\nversion=test\n' > "$TEMP/module/module.prop"
# 小文件可能自动使用 Store；可压缩内容才能验证实际压缩方法。
{
  count=0
  while [ "$count" -lt 128 ]; do
    printf '%s\n' 'anonymous module packaging fixture: core and manager compression verification'
    count=$((count + 1))
  done
} > "$TEMP/module/bin/netproxyd"
printf '{}\n' > "$TEMP/module/defaults/config/singbox/config.json"
cp "$ROOT/src/defaults/inbound/android.json" "$TEMP/module/defaults/inbound/android.json"
cp "$ROOT/src/defaults/config/netproxy.json" "$TEMP/module/defaults/config/"
cp "$ROOT/src/defaults/config/schema.json" "$TEMP/module/defaults/config/"
web="$TEMP/web"
mkdir -p "$web/licenses" "$web/composeResources/catalog"
web_js=netproxy.0123456789abcdefabcd.js
printf '<script defer src="./%s"></script>\n' "$web_js" > "$web/index.html"
printf '%s\n' 'anonymous JS fixture' > "$web/${web_js}"
printf '%s\n' 'anonymous source map fixture' > "$web/${web_js}.map"
printf '%s\n' 'anonymous Wasm fixture' > "$web/panel.wasm"
printf '%s\n' 'anonymous Compose resource fixture' > "$web/composeResources/catalog/strings.cvr"
cp "$ROOT/LICENSE" "$ROOT/NOTICE" "$web/licenses/"
if sh "$ROOT/.github/scripts/stage-web-panel.sh" "$web" "$TEMP/unlicensed"; then
  printf '%s\n' '缺少编辑器许可证时不能分发面板' >&2
  exit 1
fi
cp "$ROOT/src/manager/android/src/main/assets/licenses/Scripta-LICENSE.txt" "$web/licenses/"

mv "$web/${web_js}" "$web/netproxy.00000000000000000000.js"
if sh "$ROOT/.github/scripts/stage-web-panel.sh" "$web" "$TEMP/mismatch"; then
  printf '%s\n' '入口与脚本指纹不匹配时不能分发面板' >&2
  exit 1
fi
mv "$web/netproxy.00000000000000000000.js" "$web/${web_js}"

sh "$ROOT/.github/scripts/stage-web-panel.sh" "$web" "$TEMP/panel"
test ! -e "$TEMP/panel/${web_js}.map"

sh "$ROOT/.github/scripts/package-module.sh" "$TEMP/module" "$TEMP/output" module.zip > "$TEMP/package.log"
cp "$TEMP/output/module.zip" "$TEMP/before.zip"
if sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/module.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$web" >/dev/null 2>&1; then
  printf '%s\n' '缺少 APK 时不能完成模块包' >&2
  exit 1
fi
cmp "$TEMP/before.zip" "$TEMP/output/module.zip"
: > "$TEMP/module/NetProxy.apk"
if sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/module.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$web" >/dev/null 2>&1; then
  printf '%s\n' '空 APK 时不能完成模块包' >&2
  exit 1
fi
cmp "$TEMP/before.zip" "$TEMP/output/module.zip"
cp "$TEMP/module/bin/netproxyd" "$TEMP/module/NetProxy.apk"
for dex in missing empty; do
  if [ "$dex" = empty ]; then : > "$TEMP/module/bin/android-platform.dex"; fi
  if sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/module.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$web" >/dev/null 2>&1; then
    printf '%s\n' '缺少或空 DEX 时不能完成模块包' >&2
    exit 1
  fi
  cmp "$TEMP/before.zip" "$TEMP/output/module.zip"
done
printf '%s\n' 'anonymous dex packaging fixture' > "$TEMP/module/bin/android-platform.dex"
if sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/module.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$TEMP/missing-web" >/dev/null 2>&1; then
  printf '%s\n' '缺少 Web 产物时不能完成模块包' >&2
  exit 1
fi
cmp "$TEMP/before.zip" "$TEMP/output/module.zip"
7z l -slt "$TEMP/before.zip" bin/netproxyd > "$TEMP/before.core"
sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/module.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$web" >> "$TEMP/package.log"
7z l -slt "$TEMP/output/module.zip" | tr '\\' '/' > "$TEMP/module.list"
assert_contains "$TEMP/module.list" 'Path = module.prop'
[ "$(grep -c '^Path = module.prop$' "$TEMP/module.list")" -eq 1 ]
7z l -slt "$TEMP/output/module.zip" module.prop > "$TEMP/prop.list"
assert_contains "$TEMP/prop.list" 'Method = Store'
assert_contains "$TEMP/module.list" 'Path = defaults/inbound/android.json'
assert_not_contains "$TEMP/module.list" 'Path = config/ebpf/ebpf.conf'
assert_contains "$TEMP/module.list" 'Path = defaults/config/netproxy.json'
assert_contains "$TEMP/module.list" 'Path = defaults/config/schema.json'
assert_not_contains "$TEMP/module.list" 'Path = runtime/'
assert_contains "$TEMP/module.list" 'Path = NetProxy.apk'
assert_not_contains "$TEMP/module.list" 'Path = webroot/.*\.map$'
for file in index.html "$web_js" panel.wasm licenses/LICENSE licenses/NOTICE licenses/Scripta-LICENSE.txt composeResources/catalog/strings.cvr; do
  assert_contains "$TEMP/module.list" "Path = webroot/$file"
  7z x -so "$TEMP/output/module.zip" "webroot/$file" > "$TEMP/extracted"
  cmp "$web/$file" "$TEMP/extracted"
  cmp "$web/$file" "$TEMP/panel/$file"
done
[ "$(find "$TEMP/output" -type f | wc -l)" -eq 1 ]
7z l -slt "$TEMP/output/module.zip" bin/netproxyd > "$TEMP/core.list"
grep -Eiq '^Method = xz$' "$TEMP/core.list" || {
  printf '%s\n' '模块核心未使用 XZ 压缩' >&2
  exit 1
}
grep -E '^(Packed Size|CRC|Method) = ' "$TEMP/before.core" > "$TEMP/before.compression"
grep -E '^(Packed Size|CRC|Method) = ' "$TEMP/core.list" > "$TEMP/after.compression"
cmp "$TEMP/before.compression" "$TEMP/after.compression"
for file in module.prop bin/netproxyd defaults/config/singbox/config.json defaults/inbound/android.json NetProxy.apk bin/android-platform.dex; do
  7z x -so "$TEMP/output/module.zip" "$file" > "$TEMP/extracted"
  cmp "$TEMP/module/$file" "$TEMP/extracted"
done
7z l -slt "$TEMP/output/module.zip" NetProxy.apk > "$TEMP/apk.list"
assert_contains "$TEMP/apk.list" 'Method = Store'
if sh "$ROOT/.github/scripts/package-module.sh" "$TEMP/module" "$TEMP/output" module.zip >/dev/null 2>&1; then
  printf '%s\n' '打包程序不应复用已有输出归档' >&2
  exit 1
fi
if sh "$ROOT/.github/scripts/complete-module.sh" "$TEMP/output/missing.zip" "$TEMP/module/NetProxy.apk" "$TEMP/module/bin/android-platform.dex" "$web" >/dev/null 2>&1; then
  printf '%s\n' '不能从缺失的模块内容生成发行包' >&2
  exit 1
fi
[ ! -e "$TEMP/output/missing.zip" ]

printf '%s\n' 'module packaging test passed'
