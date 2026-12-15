import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync } from 'node:fs'
import { test } from 'node:test'

const root = new URL('../', import.meta.url)
const readJSON = path => JSON.parse(readFileSync(new URL(path, root), 'utf8'))
const config = readJSON('src/module/config/singbox/config.json')
const managed = readJSON('src/module/config/inbound/inbound.json')
const upstream = readJSON('tests/fixtures/singbox-upstream.json')
const { raw: resources, singBox } = readJSON('.github/resources.json')
const list = value => value === undefined ? [] : Array.isArray(value) ? value : [value]
const proxyServices = [
  'geosite/category-ai-!cn', 'geosite/github', 'geosite/youtube', 'geosite/google',
  'geosite/telegram', 'geosite/netflix', 'geosite/spotify',
]

test('模块设置只有 module.json 默认文件，字段使用 JSON 原生类型', () => {
  assert.equal(existsSync(new URL('src/module/config/module.conf', root)), false)
  assert.deepEqual(readJSON('src/module/config/module.json'), {
    auto_start: false,
    wifi: { enabled: false, mode: 'blacklist', blacklist: [], whitelist: [], proxy_on_non_wifi: true },
  })
})

test('默认配置只提供 Proxy 和 Auto 策略组，并保留模式与 DNS 语义', () => {
  const expected = structuredClone(upstream)
  expected.$schema = `https://raw.githubusercontent.com/${singBox.repo}/${singBox.currentVersion}/docs/schema.json`
  expected.route.default_http_client = 's-download'
  expected.log.output = 'stderr'
  expected.experimental.cache_file.path = '/data/adb/modules/netproxy/config/singbox/cache.db'
  expected.experimental.clash_api.external_controller = '127.0.0.1:9999'
  delete expected.experimental.clash_api.external_ui
  delete expected.experimental.clash_api.external_ui_download_url
  expected.services[0].listen = '127.0.0.1'
  expected.services[0].listen_port = 9090
  expected.services[0].dashboard.path = '/data/adb/modules/netproxy/webroot/sing-box-dashboard'
  expected.inbounds = expected.inbounds.filter(inbound => inbound.type !== 'ebpf')
  expected.inbounds[0].listen = '127.0.0.1'
  expected.outbounds = [
    { type: 'selector', tag: 'Proxy', outbounds: ['Auto', 'block', 'direct'], use_all_providers: true, default: 'Auto', interrupt_exist_connections: true },
    { type: 'urltest', tag: 'Auto', outbounds: ['block'], use_all_providers: true },
    { type: 'direct', tag: 'direct' },
    { type: 'block', tag: 'block' },
  ]
  delete expected.providers
  for (const rule of expected.route.rule_set) {
    if (rule.type === 'remote') {
      rule.initial_path = rule.path.replace('./source/rule_set/', './rules/remote/')
      delete rule.path
    } else {
      rule.path = rule.path.replace('./source/', './rules/local/')
    }
  }
  const renameModes = rules => {
    for (const rule of rules) {
      if (rule.clash_mode === 'Global') rule.clash_mode = 'Proxy'
      if (rule.clash_mode === 'AllowAds') rule.clash_mode = 'RuleAllowAds'
      if (rule.rules) renameModes(rule.rules)
    }
  }
  renameModes(expected.dns.rules)
  renameModes(expected.route.rules)
  const [global, direct, , , ads] = expected.dns.rules
  ads.rules[1].match_response = true
  const respond = { match_response: true, response_rcode: 'NOERROR', action: 'respond' }
  expected.dns.rules = [
    global, direct,
    { action: 'evaluate', server: 'dns-proxy' },
    { match_response: true, rule_set: 'direct', action: 'route', server: 'dns-direct' },
    { ...respond, rule_set: 'proxy' },
    { match_response: true, rule_set: 'proxy', action: 'route', server: 'dns-proxy' },
    ads,
    { rule_set: 'geosite/bilibili', action: 'route', server: 'dns-direct' },
    {
      type: 'logical', mode: 'and',
      rules: [{ rule_set: ['geosite/apple-cn', 'geosite/cn'] }, { invert: true, rule_set: proxyServices }],
      action: 'route', server: 'dns-direct',
    },
    respond,
  ]
  expected.route.rules.push({ clash_mode: 'Rule', action: 'route', outbound: expected.route.final })
  const directIndex = expected.route.rules.findIndex(rule => rule.clash_mode === 'Direct')
  expected.route.rules.unshift(...expected.route.rules.splice(directIndex, 1))
  expected.route.rule_set.find(rule => list(rule.tag).includes('geosite/google')).tag.push(
    'geosite/github', 'geosite/youtube', 'geosite/telegram', 'geosite/spotify', 'geosite/bilibili', 'geosite/netflix',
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
  assert.equal(config.experimental.clash_api.default_mode, 'Rule')
  const modes = rules => rules.flatMap(rule => [...list(rule.clash_mode), ...modes(rule.rules ?? [])])
  assert.deepEqual([...new Set([...modes(config.route.rules), ...modes(config.dns.rules)])].sort(),
    ['Direct', 'Proxy', 'Rule', 'RuleAllowAds'])
})

test('默认远程规则使用内置文件兜底，在线更新独立存入 cache_file', () => {
  const client = config.http_clients.find(item => item.tag === config.route.default_http_client)
  assert.equal(client.detour, 'Proxy')
  assert.equal(config.experimental.cache_file.enabled, true)
  for (const rule of config.route.rule_set.filter(rule => rule.type === 'remote')) {
    assert.equal(Object.hasOwn(rule, 'path'), false, '安装包替换内置规则时不能覆盖核心的下载缓存')
    assert.ok(rule.initial_path)
    for (const tag of list(rule.tag)) {
      const path = `src/module/config/singbox/${rule.initial_path.replace(/^\.\//, '').replaceAll('{tag}', tag)}`
      const resource = resources.find(resource => resource.path === path)
      assert.ok(resource, `${tag} 未登记资源更新来源`)
      assert.equal(decodeURI(resource.url), decodeURI(rule.url.replaceAll('{tag}', tag)))
      const content = readFileSync(new URL(path, root))
      assert.ok(content.length > 0, `${tag} 内置规则为空`)
      assert.equal(createHash('sha256').update(content).digest('hex'), resource.currentSha256, tag)
      if (rule.format === 'binary') {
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

test('受管入站默认选择 TUN，保留备用 eBPF 参数及关闭共享偏好', () => {
  assert.deepEqual(Object.keys(managed), ['backend', 'root_policy', 'app', 'ebpf', 'tun'])
  assert.equal(managed.root_policy, 'include')
  assert.equal(managed.backend, 'tun')
  assert.deepEqual(managed.app, { enabled: false, mode: 'blacklist', proxy_apps: [], bypass_apps: [] })
  assert.deepEqual(managed.ebpf, {
    type: 'ebpf', tag: 'netproxy-in', network: ['tcp', 'udp'], udp_timeout: '5m', tc_priority: 1,
    local: {
      enabled: true, data_plane: 'socket_assign', dns_mode: 'respect_policy', ipv6: true,
      bypass_private_address: true, bypass_rule_set: ['geoip/cn'],
    },
    shared: {
      enabled: false, data_plane: 'socket_assign', dns_mode: 'hijack', interface: ['wlan2'],
      ipv6: true, bypass_private_address: true, bypass_rule_set: ['geoip/cn'],
    },
  })
})

test('默认 TUN 只接管本机，不固定上游路由和性能参数', () => {
  assert.deepEqual(managed.tun, {
    type: 'tun', tag: 'netproxy-in', interface_name: 'netproxy',
    address: ['172.19.0.1/30', 'fdfe:dcba:9876::1/126'],
    auto_route: true, auto_redirect: true, include_interface: ['lo'], dns_mode: 'hijack',
  })
  assert.equal(config.route.auto_detect_interface, true)
  assert.ok(config.inbounds.every(inbound => !['ebpf', 'tun'].includes(inbound.type) && inbound.tag !== 'netproxy-in'))
})
