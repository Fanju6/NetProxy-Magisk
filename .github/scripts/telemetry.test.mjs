import { test } from 'node:test'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

function run(script, env = {}) {
  return execFileSync(process.execPath, [fileURLToPath(new URL('./telemetry-' + script + '.mjs', import.meta.url))],
    { encoding: 'utf8', env: { ...process.env, ...env }, stdio: 'pipe' })
}

test('三端仅在分发构建注入已校验的项目参数', () => {
  const env = { NETPROXY_TELEMETRY_REQUIRED: '1', POSTHOG_PROJECT_TOKEN: 'phc_fixture', POSTHOG_HOST: 'https://us.i.posthog.com' }
  assert.equal(run('flags', { ...env, NETPROXY_TELEMETRY_REQUIRED: '0' }), '')
  for (const [ref, channel] of [['refs/heads/main', 'nightly'], ['refs/tags/v9.0.0', 'release']]) {
    const flags = run('flags', { ...env, GITHUB_REF: ref })
    for (const value of ['Channel=' + channel, 'ProjectToken=phc_fixture', 'IngestionHost=' + env.POSTHOG_HOST, 'CoreVersion=v']) {
      assert.ok(flags.includes('/telemetry.' + value))
    }
  }
  for (const token of ['', 'phx_personal', 'phc_', 'phc_bad -X main.version=x']) {
    assert.throws(() => run('flags', { ...env, POSTHOG_PROJECT_TOKEN: token }))
  }
  assert.throws(() => run('flags', { ...env, POSTHOG_HOST: 'http://localhost' }))
})

test('统计模板仅输出聚合查询，桌面与移动布局均不重叠', () => {
  const { template } = JSON.parse(run('dashboard'))
  assert.equal(template.dashboard_filters.date_from, '-30d')
  assert.equal(template.tiles.filter(t => t.type === 'TEXT').length, 4)
  for (const [size, width] of [['sm', 12], ['xs', 1]]) {
    const cells = new Set()
    for (const tile of template.tiles) {
      const { x, y, w, h } = tile.layouts[size]
      assert.ok(w > 0 && h > 0 && x >= 0 && x + w <= width)
      for (let i = x; i < x + w; i++) for (let j = y; j < y + h; j++) {
        const cell = i + ':' + j
        assert.ok(!cells.has(cell))
        cells.add(cell)
      }
      if (tile.type === 'TEXT') continue
      const sql = tile.query.source.query
      assert.match(sql, /uniqExact|count\(/)
      assert.doesNotMatch(sql, /SELECT\s+(?:\*|distinct_id\s+FROM)|[;,]\s*$/i)
      if (tile.query.display !== 'BoldNumber') assert.ok(sql.includes('{filters}'))
    }
  }
})
