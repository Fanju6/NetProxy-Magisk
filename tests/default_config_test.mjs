import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync } from 'node:fs'
import { test } from 'node:test'

const root = new URL('../', import.meta.url)
const readJSON = path => JSON.parse(readFileSync(new URL(path, root), 'utf8'))
const config = readJSON('src/defaults/config/singbox/config.json')
const managed = readJSON('src/defaults/inbound/android.json')
const upstream = readJSON('tests/fixtures/singbox-upstream.json')
const { raw: resources, singBox } = readJSON('.github/resources.json')
const list = value => value === undefined ? [] : Array.isArray(value) ? value : [value]
const proxyServices = ['geosite/category-ai-!cn', 'geosite/google']

test('模块设置只有 netproxy.json 默认文件，字段使用 JSON 原生类型', () => {
  assert.equal(existsSync(new URL('src/defaults/config/module.conf', root)), false)
  assert.deepEqual(readJSON('src/defaults/config/netproxy.json'), {
    auto_start: false,
    traffic_statistics: true,
    api: { listen: '127.0.0.1:9090', secret: 'NETPROXY', allow_origins: [] },
    wifi: { enabled: false, mode: 'blacklist', blacklist: [], whitelist: [], proxy_on_non_wifi: true },
  })
})

test('默认配置只提供 Proxy 和 Auto 策略组，并保留模式与 DNS 语义', () => {
  const expected = structuredClone(upstream)
  expected.$schema = `https://raw.githubusercontent.com/${singBox.repo}/${singBox.currentVersion}/docs/schema.json`
  expected.route.default_http_client = 's-download'
  expected.log = { level: 'warn', timestamp: true }
  delete expected.experimental.clash_api.default_mode
  assert.equal(config.route.find_process, true)
  expected.experimental.cache_file.path = '../../data/singbox/cache.db'
  expected.experimental.clash_api.external_controller = '127.0.0.1:9092'
  delete expected.experimental.clash_api.external_ui
  delete expected.experimental.clash_api.external_ui_download_url
  expected.services[0].listen = '127.0.0.1'
  expected.services[0].listen_port = 9091
  expected.services[0].secret = 'NETPROXY'
  expected.experimental.clash_api.secret = 'NETPROXY'
  delete expected.services[0].dashboard
  expected.inbounds = expected.inbounds.filter(inbound => inbound.type !== 'ebpf')
  expected.inbounds[0].listen = '127.0.0.1'
  expected.outbounds = [
    { type: 'selector', tag: 'Proxy', outbounds: ['Auto', 'block', 'direct'], use_all_providers: true, default: 'Auto', interrupt_exist_connections: true },
    { type: 'urltest', tag: 'Auto', outbounds: ['block'], use_all_providers: true },
    { type: 'direct', tag: 'direct' },
    { type: 'block', tag: 'block' },
  ]
  delete expected.providers
  expected.route.rule_set = expected.route.rule_set.filter(rule => rule.type === 'remote')
  for (const rule of expected.route.rule_set) {
    rule.initial_path = rule.path.replace('./source/rule_set/', './rules/remote/')
    delete rule.path
    delete rule.format
    delete rule.update_interval
  }
  for (const { rules } of [expected.dns, expected.route]) {
    rules.find(rule => rule.clash_mode === 'Global').clash_mode = 'Proxy'
  }
  expected.route.rules = expected.route.rules.filter(rule => !['proxy', 'direct'].includes(rule.rule_set))
  expected.route.rules[expected.route.rules.findIndex(rule => rule.action === 'reject')] =
    { rule_set: ['Ads_AWAvenue', 'geosite/category-ads-all'], action: 'reject' }
  expected.dns.rules = [
    ...expected.dns.rules.slice(0, 2),
    { rule_set: 'geosite/category-ads-all', action: 'reject', no_drop: true },
    { rule_set: 'geosite/bilibili', action: 'route', server: 'dns-direct' },
    { rule_set: proxyServices, action: 'route', server: 'dns-proxy' },
    { rule_set: ['geosite/apple-cn', 'geosite/cn'], action: 'route', server: 'dns-direct' },
  ]
  expected.route.rules.push({ clash_mode: 'Rule', action: 'route', outbound: expected.route.final })
  const directIndex = expected.route.rules.findIndex(rule => rule.clash_mode === 'Direct')
  expected.route.rules.unshift(...expected.route.rules.splice(directIndex, 1))
  const sets = expected.route.rule_set.find(rule => list(rule.tag).includes('geosite/google'))
  sets.tag = [...sets.tag.filter(tag => tag !== 'geoip/telegram'), 'geosite/bilibili']
  const resolve = expected.route.rules.findIndex(rule => rule.action === 'resolve')
  expected.route.rules.splice(resolve + 1, 3,
    { ip_is_private: true, action: 'route', outbound: 'direct' },
    { rule_set: 'geoip/cn', action: 'route', outbound: 'direct' },
  )
  const serviceIndex = expected.route.rules.findIndex(rule => list(rule.rule_set).includes('geosite/category-ai-!cn'))
  assert.ok(serviceIndex >= 0)
  expected.route.rules.splice(serviceIndex, 1,
    { rule_set: 'geosite/bilibili', action: 'route', outbound: 'direct' },
    { rule_set: proxyServices, action: 'route', outbound: 'Proxy' },
  )
  assert.deepEqual(config, expected)
})

test('应用规则优先于地域兜底，且所有路由目标都是已定义的原生出站', () => {
  const region = config.route.rules.findIndex(rule => list(rule.rule_set).includes('geosite/cn'))
  const blockedAds = config.route.rules.findIndex(rule => rule.action === 'reject')
  for (const ruleSet of ['geosite/bilibili', ...proxyServices]) {
    const target = ruleSet === 'geosite/bilibili' ? 'direct' : 'Proxy'
    const ruleIndex = config.route.rules.findIndex(rule => list(rule.rule_set).includes(ruleSet) && rule.outbound === target)
    assert.ok(blockedAds < ruleIndex && ruleIndex < region, ruleSet)
  }
  const tags = new Set(config.outbounds.map(outbound => outbound.tag))
  for (const tag of [config.route.final, ...config.route.rules.flatMap(rule => list(rule.outbound))]) {
    assert.ok(tags.has(tag), tag)
  }
})

test('默认规则显式提供 Rule，保存其他默认模式后仍可切回', () => {
  const rule = config.route.rules.at(-1)
  assert.deepEqual(rule, { clash_mode: 'Rule', action: 'route', outbound: config.route.final })
  assert.equal(config.experimental.clash_api.default_mode, undefined)
  const modes = rules => rules.flatMap(rule => [...list(rule.clash_mode), ...modes(rule.rules ?? [])])
  assert.deepEqual([...new Set([...modes(config.route.rules), ...modes(config.dns.rules)])].sort(),
    ['Direct', 'Proxy', 'Rule'])
})

test('默认远程规则使用内置文件兜底，在线更新独立存入 cache_file', () => {
  const client = config.http_clients.find(item => item.tag === config.route.default_http_client)
  assert.equal(client.detour, 'Proxy')
  assert.equal(config.experimental.cache_file.enabled, true)
  assert.deepEqual(config.route.rule_set.flatMap(rule => list(rule.tag)).sort(), resources.map(r => r.name).sort())
  for (const rule of config.route.rule_set.filter(rule => rule.type === 'remote')) {
    assert.equal(Object.hasOwn(rule, 'path'), false, '安装包替换内置规则时不能覆盖核心的下载缓存')
    assert.ok(rule.initial_path)
    for (const tag of list(rule.tag)) {
      const path = `src/defaults/${rule.initial_path.replace(/^\.\//, '').replaceAll('{tag}', tag)}`
      const resource = resources.find(resource => resource.path === path)
      assert.ok(resource, `${tag} 未登记资源更新来源`)
      assert.equal(decodeURI(resource.url), decodeURI(rule.url.replaceAll('{tag}', tag)))
      const content = readFileSync(new URL(path, root))
      assert.ok(content.length > 0, `${tag} 内置规则为空`)
      assert.equal(createHash('sha256').update(content).digest('hex'), resource.currentSha256, tag)
      if (path.endsWith('.srs')) {
        assert.equal(content.subarray(0, 3).toString(), 'SRS', tag)
      }
    }
  }
})

test('eBPF 默认绕过引用与上游和静态规则一致', () => {
  const localBypass = managed.ebpf.local.bypass_rule_set
  const sharedBypass = managed.ebpf.shared.bypass_rule_set
  const inbound = upstream.inbounds.find(inbound => inbound.type === 'ebpf')
  assert.deepEqual(localBypass, inbound.local.bypass_rule_set)
  assert.deepEqual(sharedBypass, inbound.shared.bypass_rule_set)
  assert.equal(Object.hasOwn(managed.ebpf, 'bypass_rule_set'), false)
  const tags = config.route.rule_set.flatMap(rule => list(rule.tag))
  for (const tag of [...localBypass, ...sharedBypass]) assert.ok(tags.includes(tag), `${tag} 未在静态配置声明`)
})

test('三端默认入站均关闭 IPv6 接管', () => {
  for (const platform of ['android', 'windows', 'linux']) {
    const inbound = readJSON(`src/defaults/inbound/${platform}.json`)
    if (platform === 'android') {
      assert.equal(inbound.ebpf.local.ipv6, false)
      assert.equal(inbound.ebpf.shared.ipv6, false)
    }
    assert.deepEqual(inbound.tun.address, ['172.19.0.1/30'])
  }
})

test('受管入站默认选择 TUN，保留备用 eBPF 参数及关闭共享偏好', () => {
  assert.deepEqual(Object.keys(managed), ['backend', 'root_policy', 'app', 'ebpf', 'tun'])
  assert.equal(managed.root_policy, 'include')
  assert.equal(managed.backend, 'tun')
  assert.deepEqual(managed.app, { enabled: false, mode: 'blacklist', proxy_apps: [], bypass_apps: [] })
  assert.deepEqual(managed.ebpf, {
    type: 'ebpf', tag: 'netproxy-in', network: ['tcp', 'udp'], udp_timeout: '5m', tc_priority: 1,
    local: {
      enabled: true, data_plane: 'socket_assign', dns_mode: 'respect_policy', ipv6: false,
      bypass_private_address: true, bypass_rule_set: ['geoip/cn'],
    },
    shared: {
      enabled: false, data_plane: 'socket_assign', dns_mode: 'hijack', interface: ['wlan2'],
      ipv6: false, bypass_private_address: true, bypass_rule_set: ['geoip/cn'],
    },
  })
})

test('默认 TUN 只接管本机，不固定上游路由和性能参数', () => {
  assert.deepEqual(managed.tun, {
    type: 'tun', tag: 'netproxy-in', interface_name: 'netproxy',
    address: ['172.19.0.1/30'],
    auto_route: true, auto_redirect: true, include_interface: ['lo'], dns_mode: 'hijack',
  })
  assert.equal(config.route.auto_detect_interface, true)
  assert.ok(config.inbounds.every(inbound => !['ebpf', 'tun'].includes(inbound.type) && inbound.tag !== 'netproxy-in'))
})
