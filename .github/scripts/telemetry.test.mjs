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
  assert.equal(template.dashboard_filters.date_from, '-29d')
  assert.equal(template.tiles.filter(t => t.type === 'TEXT').length, 4)
  const charts = template.tiles.filter(t => t.type === 'INSIGHT')
  assert.equal(new Set(charts.map(t => t.name)).size, charts.length)
  const fixed = charts.filter(t => !t.query.source.filters)
  assert.equal(fixed.length, 4)
  for (const { query: { display, source } } of charts) {
    assert.match(source.query, /\b(?:uniqExact|count)(?:If)?\(/)
    assert.doesNotMatch(source.query, /SELECT\s+(?:\*|distinct_id\s+FROM)|[;,]\s*$/i)
    if (source.filters) {
      assert.deepEqual(source.filters.dateRange, template.dashboard_filters)
      assert.ok(source.query.includes('{filters}'))
    } else {
      assert.equal(display, 'BoldNumber')
      assert.match(source.query, /uniqExact\(distinct_id\).*'device_active', 'module_active'/)
      assert.doesNotMatch(source.query, /\{filters\}/)
    }
  }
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
    }
  }
})

test('三端统计按最近一次活跃快照归类，只用 V9 核心事件衡量稳定性', () => {
  const { template } = JSON.parse(run('dashboard'))
  const queries = template.tiles.filter(t => t.query).map(t => t.query.source.query)
  for (const key of ['module_version', 'os_build', 'distribution', 'backend', 'auto_start', 'app_proxy', 'shared_network']) {
    const query = queries.find(sql => sql.includes('properties.' + key))
    assert.ok(query?.includes('argMax(tuple(') && query.includes('GROUP BY distinct_id'), key)
  }
  for (const event of ['core_start', 'core_unexpected_exit']) {
    assert.ok(queries.some(sql => sql.includes("'" + event + "'")), event)
  }
  assert.ok(queries.every(sql => !sql.includes('service_start_result')))
  const apps = queries.find(sql => sql.includes('properties.app_proxy'))
  assert.ok(apps.includes("countIf(s.2 IN ('true','false'))"))
  assert.ok(apps.includes("if(samples > 0") && apps.includes("'未上报'"))
  assert.doesNotMatch(apps, /AND properties\.platform = 'android'/)
  const failures = queries.find(sql => sql.includes('properties.failure_reason'))
  assert.match(failures, /properties\.failure_stage/)
  for (const reason of ['port_in_use', 'core_exit', 'api_timeout', 'config_invalid']) {
    assert.ok(failures.includes("'" + reason + "'"), reason)
  }
  assert.match(failures, /ELSE '未上报'/)
})
