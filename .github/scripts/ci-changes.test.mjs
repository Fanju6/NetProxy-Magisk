import assert from 'node:assert/strict'
import test from 'node:test'
import { checksForEvent, checksForRange, classifyChanges, lastVerifiedCommit } from './ci-changes.mjs'

const allChecks = { module: true, core: true, android: true, web: true, windows: true, linux: true, docs: true }
const noChecks = { module: false, core: false, android: false, web: false, windows: false, linux: false, docs: false }

for (const [enabled, paths] of [
  ['module windows', ['src/packaging/windows/package.ps1']],
  ['module linux', ['src/packaging/linux/package.sh']],
  ['module windows linux', ['src/manager/desktop/build.gradle.kts', 'src/manager/shared/src/desktopMain/Main.kt']],
  ['module android', ['src/manager/android/src/main/MainActivity.kt', 'src/manager/shared/src/androidMain/Input.kt',
    'src/manager/shared/src/androidHostTest/PolicyTest.kt']],
  ['module web', ['src/manager/web/build.gradle.kts', 'src/manager/shared/src/wasmJsMain/Input.kt']],
  ['module android windows linux', ['src/manager/shared/src/jvmCommonMain/Client.kt']],
  ['module web windows linux', ['src/manager/shared/src/skikoMain/Input.kt', 'LICENSE', 'NOTICE']],
  ['module android web windows linux', ['src/manager/shared/build.gradle.kts', 'src/manager/gradle/libs.versions.toml',
    'src/manager/shared/src/commonMain/composeResources/files/sing-box.schema.json', 'src/manager/shared/src/newMain/App.kt',
    'src/manager/android/src/main/res/drawable-nodpi/netproxy_icon_artwork.png', 'src/manager/android/src/main/assets/licenses/Scripta-LICENSE.txt']],
  ['module core android', ['src/netproxyd/android-platform/build.gradle.kts']],
  ['module core android windows linux', ['src/netproxyd/internal/host/app.go', 'src/defaults/config/singbox/config.json', 'src/defaults/inbound/android.json',
    '.github/workflows/ci.yml', '.github/workflows/build-windows.yml', '.github/workflows/build-linux.yml', '.github/actions/build-module/action.yml', '.github/workflows/publish-kernelsu.yml']],
  ['module core web windows linux', ['VERSION']],
  ['module core android web windows linux', ['.github/actions/build-web/action.yml', '.github/actions/build-manager/action.yml']],
  ['module core', ['src/packaging/android/customize.sh']],
  ['core', ['tests/ci_verify.sh', 'module.yaml', '.github/kernelsu/README.md', '.github/kernelsu/icon.png',
    '.github/scripts/render-update-report.mjs', '.github/workflows/update-resources.yml', '.github/scripts/update-resources.test.mjs']],
  ['docs', ['docs/index.md', '.github/workflows/docs.yml']],
  ['', ['.github/ISSUE_TEMPLATE/bug_report.yml', 'README.md']],
]) {
  test('变更分类：' + (enabled || '无需构建'), () => {
    for (const path of paths) {
      const expected = { ...noChecks }
      for (const key of enabled.split(' ').filter(Boolean)) expected[key] = true
      assert.deepEqual(classifyChanges([path]), expected, path)
    }
  })
}

test('统一验证入口与范围规则修改必须执行全部检查', () => {
  for (const path of ['tests/verify.sh', '.github/scripts/ci-changes.mjs', '.github/workflows/verify.yml', '.gitattributes']) {
    assert.deepEqual(classifyChanges([path]), allChecks)
  }
})

test('文档与 Issue 模板不触发模块打包', () => {
  assert.deepEqual(classifyChanges(['docs/index.md', 'README.md']), {
    ...noChecks, docs: true,
  })
  assert.deepEqual(classifyChanges(['.github/ISSUE_TEMPLATE/bug_report.yml']), noChecks)
  assert.deepEqual(classifyChanges([]), noChecks)
  assert.deepEqual(classifyChanges(['src/manager/old name.kt', 'src/manager/新文件.kt']), {
    module: true, core: false, android: true, web: true, windows: true, linux: true, docs: false,
  })
})

test('手动、首次推送与失效基线不能跳过检查', () => {
  for (const [event, before] of [
    ['workflow_dispatch', undefined], ['push', '0'.repeat(40)],
    ['push', undefined], ['push', 'invalid'], ['push', 'f'.repeat(40)],
  ]) {
    assert.deepEqual(checksForEvent(event, before, 'a'.repeat(40)), allChecks)
  }
})

test('查询同分支上次成功的 push，跳过失败或取消的运行', () => {
  const sha = 'a'.repeat(40)
  const base = lastVerifiedCommit({ GITHUB_REPOSITORY: 'owner/repo', GITHUB_REF_NAME: 'main' }, (command, args, options) => {
    assert.equal(command, 'gh')
    assert.ok(args.includes('repos/owner/repo/actions/workflows/ci.yml/runs'))
    for (const query of ['branch=main', 'event=push', 'status=success', 'per_page=1']) {
      assert.ok(args.includes(query))
    }
    assert.equal(options.timeout, 15_000)
    return sha + '\n'
  })
  assert.equal(base, sha)
  assert.deepEqual(checksForEvent('push', base, 'b'.repeat(40), (command, args) => {
    assert.equal(command, 'git')
    assert.deepEqual(args, ['diff', '--name-only', '--no-renames', '-z', sha, 'b'.repeat(40), '--'])
    return 'src/packaging/android/customize.sh\0src/manager/新 文件.kt\0'
  }), { ...allChecks, docs: false })
})

test('PR 以基准与头提交准确判断验证范围', () => {
  const base = 'a'.repeat(40)
  const head = 'b'.repeat(40)
  assert.deepEqual(checksForRange(base, head, (command, args) => {
    assert.equal(command, 'git')
    assert.deepEqual(args, ['diff', '--name-only', '--no-renames', '-z', base, head, '--'])
    return 'docs/guide/quick-start.md\0'
  }), { ...noChecks, docs: true })
})

test('查询失败或范围不可得时保守执行全部检查', () => {
  for (const query of [() => '', () => { throw new Error('API unavailable') }]) {
    const base = lastVerifiedCommit({}, query)
    assert.deepEqual(checksForEvent('push', base, 'a'.repeat(40)), allChecks)
  }
  assert.deepEqual(checksForRange('invalid', 'a'.repeat(40)), allChecks)
})

test('API 契约变化验证 Go 与文档，无需重新打包', () => {
  for (const path of ['docs/public/openapi.json', 'docs/scripts/check-api.mjs']) {
    assert.deepEqual(classifyChanges([path]), { ...noChecks, core: true, docs: true })
  }
})
