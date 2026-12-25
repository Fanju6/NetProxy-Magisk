import { execFileSync } from 'node:child_process'
import { appendFileSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

function allChecks() {
  return { module: true, core: true, android: true, web: true, windows: true, linux: true, docs: true }
}

export function classifyChanges(paths) {
  const touches = (...prefixes) => paths.some(path => prefixes.some(prefix => path.startsWith(prefix)))
  if (touches('tests/verify.sh', '.gitattributes', '.github/scripts/ci-changes.mjs',
    '.github/workflows/verify.yml', '.github/actions/detect-changes/')) return allChecks()

  // 测试与周更工具只触发验证，不单独发布开发包。
  const scripts = paths.filter(path => path.startsWith('.github/scripts/'))
  const build = touches('.github/actions/', '.github/resources.json', '.github/workflows/ci.yml',
    '.github/workflows/build-windows.yml', '.github/workflows/build-linux.yml', '.github/workflows/build-module.yml', '.github/workflows/release.yml', '.github/workflows/publish-kernelsu.yml') ||
    scripts.some(path => !path.endsWith('.test.mjs') && !/^\.github\/scripts\/(update-|render-update-report|check-ebpf-schema|telemetry-dashboard)/.test(path))
  const daemon = touches('src/netproxyd/')
  // 只排除已知的专属源码集；新目录默认由所有客户端验证。
  const sourceSets = new Set(paths.filter(path => path.startsWith('src/manager/')).map(path => {
    const [, , project, dir, source] = path.split('/')
    return project === 'shared' && dir === 'src' ? source?.replace(/(Main|HostTest|Test)$/, '') : project
  }))
  const shared = [...sourceSets].some(name => !['android', 'desktop', 'web', 'jvmCommon', 'skiko', 'wasmJs'].includes(name))
  const jvm = shared || sourceSets.has('jvmCommon')
  const android = build || daemon || jvm || sourceSets.has('android') || touches('src/defaults/config/', 'src/defaults/inbound/')
  // Skiko、许可和图标同时参与 Web 与桌面打包。
  const skiko = shared || sourceSets.has('skiko') || touches('src/manager/android/src/main/assets/',
    'src/manager/android/src/main/res/drawable-nodpi/netproxy_icon_artwork.png', 'LICENSE', 'NOTICE', 'VERSION')
  const web = skiko || sourceSets.has('wasmJs') || sourceSets.has('web') || touches('.github/actions/build-manager/',
    '.github/actions/build-web/', '.github/scripts/stage-web-panel.sh')
  const desktop = build || jvm || skiko || sourceSets.has('desktop') || touches('src/defaults/') ||
    paths.some(path => path.startsWith('src/netproxyd/') && !path.startsWith('src/netproxyd/android-platform/'))
  const windows = desktop || touches('src/packaging/windows/')
  const linux = desktop || touches('src/packaging/linux/')
  const module = android || web || desktop || touches('src/packaging/')
  const core = build || daemon || scripts.length > 0 || touches('VERSION', 'src/defaults/', 'src/packaging/android/', 'tests/', 'module.yaml',
    '.github/kernelsu/', '.github/workflows/update-resources.yml', 'docs/public/openapi.json', 'docs/scripts/check-api.mjs')
  const docs = touches('docs/', '.github/workflows/docs.yml')
  return { module, core, android, web, windows, linux, docs }
}

export function lastVerifiedCommit(env, run = execFileSync) {
  try {
    return run('gh', [
      'api', '--method', 'GET', `repos/${env.GITHUB_REPOSITORY}/actions/workflows/ci.yml/runs`,
      '-f', `branch=${env.GITHUB_REF_NAME}`, '-f', 'event=push', '-f', 'status=success',
      '-f', 'per_page=1', '--jq', '.workflow_runs[0].head_sha // empty',
    ], { encoding: 'utf8', timeout: 15_000, stdio: ['ignore', 'pipe', 'pipe'] }).trim()
  } catch {
    return undefined
  }
}

function isCommitSHA(value) {
  return /^[0-9a-f]{40}$/.test(value ?? '') && !/^0+$/.test(value)
}

export function checksForRange(before, after, run = execFileSync) {
  if (!isCommitSHA(before) || !isCommitSHA(after)) return allChecks()
  try {
    // 禁用重命名检测，移动前后的路径都必须参与验证范围判断。
    const changed = run('git', ['diff', '--name-only', '--no-renames', '-z', before, after, '--'], {
      encoding: 'utf8', maxBuffer: 16 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'],
    })
    return classifyChanges(changed.split('\0').filter(Boolean))
  } catch {
    // 强制推送或浅克隆造成范围不可得时，不能跳过验证。
    return allChecks()
  }
}

export function checksForEvent(event, before, after, run = execFileSync) {
  if (event !== 'push') return allChecks()
  return checksForRange(before, after, run)
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  let base
  let checks

  if (process.env.GITHUB_EVENT_NAME === 'push') {
    // 连续推送可能取消前一轮，必须覆盖上次成功验证以来的全部变更。
    base = lastVerifiedCommit(process.env)
    checks = checksForEvent('push', base, process.env.GITHUB_SHA)
  } else if (process.env.GITHUB_EVENT_NAME === 'pull_request') {
    base = process.env.NETPROXY_BASE_SHA
    checks = checksForRange(base, process.env.NETPROXY_HEAD_SHA)
  } else {
    checks = allChecks()
  }

  console.log(`验证基线: ${base || '无法确认，执行完整验证'}`)
  const output = Object.entries(checks).map(([key, value]) => `${key}=${value}`).join('\n') + '\n'
  appendFileSync(process.env.GITHUB_OUTPUT, output)
  console.log(output.trim())
}
