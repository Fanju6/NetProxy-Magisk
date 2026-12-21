import assert from 'node:assert/strict'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { buildReport } from './render-update-report.mjs'
import { actionSpecs, checkAction, npmReport, updateRule } from './update-resources.mjs'

test('资源更新记录来源、散列与条目，重复文件和下载失败不覆盖资源', async t => {
  const dir = mkdtempSync(join(tmpdir(), 'netproxy-update-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  const item = { name: '规则', path: join(dir, 'a.srs'), repo: 'org/repo', ref: 'main',
    sourcePath: 'a/b.srs', currentCommit: 'abc' }
  const data = Buffer.from([0, 255, 1])
  const get = async () => data
  const query = t.mock.fn(async () => [{ sha: 'def' }])
  const result = await updateRule(item, get, query, async (_, sha) => sha === 'abc' ? 12 : 14)
  assert.equal(item.currentCommit, 'def')
  assert.equal(item.currentSha256, result.newSha256)
  assert.match(result.compareUrl, /abc\.\.\.def$/)
  assert.match(buildReport({ rules: [result] }).body, /规则条目：12 → 14/)
  assert.equal(await updateRule(item, get, query), undefined)
  assert.equal(await updateRule(item, async () => { throw Error('offline') }, query), undefined)
  assert.equal(query.mock.callCount(), 1)
  assert.deepEqual(readFileSync(item.path), data)
})

test('上游缺少元数据时不保留错误的来源或伪造条目数', async t => {
  const dir = mkdtempSync(join(tmpdir(), 'netproxy-update-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  const item = { path: join(dir, 'rule.srs'), currentCommit: 'old' }
  const rule = await updateRule(item, async () => Buffer.from('data'), async () => [])
  assert.equal(item.currentCommit, '')
  assert.doesNotMatch(buildReport({ rules: [rule] }).body, /规则条目：/)
})

test('Actions 按仓库和主版本去重，支持子路径和无 Release 的仓库', async () => {
  assert.deepEqual(actionSpecs([
    '  - uses: gradle/actions/setup-gradle@v5', '    uses: gradle/actions/setup-gradle@v5',
    'uses: actions/checkout@v7', 'uses: org/action@1a2b', 'uses: ./.github/actions/local',
  ].join('\n')), ['actions/checkout@v7', 'gradle/actions@v5'])
  const update = await checkAction('org/action@v5', async path =>
    path.endsWith('/latest') ? {} : 'v9.0\nv10.1.0\nv11-beta')
  assert.equal(update.latestMajor, 'v10')
  assert.equal(await checkAction('org/action@v5', async () => ({ tag_name: 'v5.2.3' })), undefined)
})

test('npm 直接依赖与锁文件变化分别统计，覆盖新增和删除', () => {
  const report = npmReport({ dependencies: { a: '1' } }, { devDependencies: { b: '2' } },
    { packages: { a: { version: '1' } } }, { packages: { b: { version: '2' } } })
  assert.deepEqual(report.changes.map(item => item.name), ['a', 'b'])
  assert.equal(report.lockfileChangeCount, 2)
})
