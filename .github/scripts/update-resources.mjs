import { execFile, execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { chmodSync, existsSync, globSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { promisify } from 'node:util'

const run = promisify(execFile)
const manifest = '.github/resources.json'
const read = file => JSON.parse(readFileSync(file, 'utf8'))
const write = (file, data) => writeFileSync(file, JSON.stringify(data, null, 2) + '\n')
const report = (name, data) => write(join(process.env.UPDATE_REPORT_DIR, name + '.json'), data)
const digest = bytes => createHash('sha256').update(bytes).digest('hex')

async function api(endpoint, ...args) {
  const { stdout } = await run('gh', ['api', endpoint, ...args], { timeout: 30000, maxBuffer: 8 << 20 })
  return args.length ? stdout : JSON.parse(stdout)
}

// 限制并发请求，同时保留资源清单中的顺序。
async function collect(items, check) {
  const results = []
  for (let i = 0; i < items.length; i += 4) {
    results.push(...await Promise.all(items.slice(i, i + 4).map(check)))
  }
  return results.filter(Boolean)
}

async function download(url) {
  const { stdout } = await run('curl', ['-fsSL', '--retry', '3', '--connect-timeout', '15', '--max-time', '90', url],
    { encoding: 'buffer', maxBuffer: 64 << 20 })
  return stdout
}

async function countRules(item, commit) {
  if (!commit || !item.metadataPath) return null
  try {
    const data = await download(`https://raw.githubusercontent.com/${item.repo}/${commit}/${item.metadataPath}`)
    return JSON.parse(data).rules.reduce((total, rule) => total +
      Object.values(rule).reduce((n, value) => n + (Array.isArray(value) ? value.length : 0), 0), 0)
  } catch { return null }
}

export async function updateRule(item, get = download, query = api, count = countRules) {
  const { name, path, repo, ref, sourcePath, currentCommit, kind = 'data' } = item
  const data = await get(item.url).catch(() => null)
  const executable = kind === 'android-arm64-executable'
  if (!data?.length || (executable && !/ELF 64-bit.*ARM aarch64/.test(
    execFileSync('file', ['-b', '-'], { input: data, encoding: 'utf8' })))) {
    console.warn('::warning::资源下载失败或格式无效，跳过: ' + path)
    return
  }
  const old = existsSync(path) ? readFileSync(path) : null
  if (old?.equals(data)) return

  const params = new URLSearchParams({ path: sourcePath, sha: ref, per_page: 1 })
  const [head] = await query(`repos/${repo}/commits?${params}`).catch(() => [])
  const latestCommit = head?.sha
  const newSha256 = digest(data)
  const oldRuleCount = await count(item, currentCommit)
  const newRuleCount = await count(item, latestCommit)
  mkdirSync(dirname(path), { recursive: true })
  writeFileSync(path, data)
  if (executable) chmodSync(path, 0o755)
  item.currentSha256 = newSha256
  item.currentCommit = latestCommit ?? ''
  return {
    name, path, kind, repo, currentCommit, latestCommit, oldRuleCount, newRuleCount,
    commitMessage: head?.commit?.message, commitDate: head?.commit?.committer?.date, commitUrl: head?.html_url,
    compareUrl: currentCommit && latestCommit && currentCommit !== latestCommit
      ? `https://github.com/${repo}/compare/${currentCommit}...${latestCommit}` : '',
    oldSize: old?.length ?? 0, newSize: data.length, oldSha256: old && digest(old), newSha256,
  }
}

export function actionSpecs(text) {
  return [...new Set(Array.from(text.matchAll(/^\s*(?:-\s*)?uses:\s*['"]?([\w.-]+\/[\w.-]+)(?:\/[\w./-]+)?@(v\d+)\b/gm),
    ([, repo, version]) => repo + '@' + version))].sort()
}

export async function checkAction(spec, query = api) {
  const [name, current] = spec.split('@')
  const release = await query(`repos/${name}/releases/latest`).catch(() => ({}))
  let latestRelease = release.tag_name
  if (!latestRelease) {
    const tags = await query(`repos/${name}/tags?per_page=100`, '--paginate', '--jq', '.[].name').catch(() => '')
    latestRelease = tags.split(/\s+/).filter(tag => /^v\d+(?:\.\d+){0,2}$/.test(tag))
      .sort((a, b) => a.localeCompare(b, 'en', { numeric: true })).at(-1)
  }
  const latestMajor = latestRelease?.match(/^v\d+/)?.[0]
  if (!latestMajor) return console.warn('::warning::无法确定最新版: ' + name)
  if (Number(latestMajor.slice(1)) <= Number(current.slice(1))) return
  const repositoryUrl = 'https://github.com/' + name
  return { name, current, latestMajor, latestRelease, repositoryUrl,
    releaseUrl: release.html_url || repositoryUrl + '/releases/tag/' + latestRelease,
    releaseName: release.name, publishedAt: release.published_at, reason: '工具链升级需人工验证' }
}

export function npmReport(before, after, oldLock, newLock) {
  function diff(a = {}, b = {}, field, version) {
    return [...new Set([...Object.keys(a), ...Object.keys(b)])].sort().flatMap(key => {
      const from = version(a[key]), to = version(b[key])
      return from === to ? [] : [{ [field]: key, from: from ?? '未安装', to: to ?? '已移除' }]
    })
  }
  const changes = ['dependencies', 'devDependencies'].flatMap(type =>
    diff(before[type], after[type], 'name', v => v).map(change => ({ ...change, type })))
  const locked = diff(oldLock.packages, newLock.packages, 'path', v => v?.version)
  return { path: 'docs', label: '文档站', changes, lockfileChanges: locked.slice(0, 20), lockfileChangeCount: locked.length }
}

export function goReport(before, after) {
  const modules = (content) => new Map([...content.matchAll(/^[\t ]+([^\s]+)[\t ]+(v[^\s]+)(?:[\t ]+\/\/ indirect)?[\t ]*$/gm)]
    .map(([, name, version]) => [name, version]))
  const oldModules = modules(before)
  const newModules = modules(after)
  return [...new Set([...oldModules.keys(), ...newModules.keys()])].sort().flatMap((name) => {
    const from = oldModules.get(name)
    const to = newModules.get(name)
    return from === to ? [] : [{ name, from: from || '未安装', to: to || '已移除' }]
  })
}

async function recordKernel(config) {
  const { repo, path, currentVersion, buildTags } = config.singBox
  const latestVersion = process.env.LATEST_VERSION
  const release = await api(`repos/${repo}/releases/tags/${latestVersion}`).catch(() => ({}))
  const file = 'src/defaults/config/singbox/config.json'
  const url = `https://raw.githubusercontent.com/${repo}/${latestVersion}/docs/schema.json`
  const updated = readFileSync(file, 'utf8').replace(JSON.stringify(read(file).$schema), () => JSON.stringify(url))
  if (JSON.parse(updated).$schema !== url) throw new Error('默认配置 Schema 更新失败')
  writeFileSync(file, updated)
  const binary = readFileSync(path)
  const sha256 = digest(binary)
  console.log('sing-box SHA-256: ' + sha256)
  report('sing-box', {
    name: 'sing-box 内核', repo, path, currentVersion, latestVersion, buildTags,
    releaseUrl: release.html_url, releaseNotes: release.body, publishedAt: release.published_at,
    compareUrl: `https://github.com/${repo}/compare/${currentVersion.split('-next.').at(-1)}...${latestVersion}`,
    oldSize: Number(process.env.OLD_SIZE), newSize: binary.length, sha256,
    checks: ['ARM64 架构', '版本信息匹配', '构建标签匹配', 'Go 版本匹配', 'CGO 已启用', '已同步 JSON Schema'],
  })
  config.singBox.currentVersion = latestVersion
  write(manifest, config)
}

if (import.meta.main) {
  const config = read(manifest)
  switch (process.argv[2]) {
    case 'kernel':
      await recordKernel(config)
      break
    case 'rules': {
      const changes = await collect(config.raw, item => updateRule(item))
      if (changes.length) write(manifest, config)
      report('rules', changes)
      break
    }
    case 'actions': {
      const files = globSync('.github/{actions,workflows}/**/*.{yml,yaml}')
      const specs = actionSpecs(files.map(file => readFileSync(file, 'utf8')).join('\n'))
      report('actions', await collect(specs, spec => checkAction(spec)))
      break
    }
    case 'npm': {
      const files = ['docs/package.json', 'docs/package-lock.json']
      const before = await Promise.all(files.map(async file => (await run('git', ['show', 'HEAD:' + file])).stdout))
      report('npm', before.some((data, i) => data !== readFileSync(files[i], 'utf8'))
        ? [npmReport(JSON.parse(before[0]), read(files[0]), JSON.parse(before[1]), read(files[1]))] : [])
      break
    }
    case 'go': {
      const file = 'src/netproxyd/go.mod'
      const before = (await run('git', ['show', 'HEAD:' + file])).stdout
      report('go', goReport(before, readFileSync(file, 'utf8')))
      break
    }
    default: throw new Error('需要指定 kernel、rules、actions 或 npm')
  }
}
