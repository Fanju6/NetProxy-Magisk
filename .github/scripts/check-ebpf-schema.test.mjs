import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { checkEbpfSchema } from './check-ebpf-schema.mjs'

const source = JSON.parse(readFileSync(new URL('../../src/manager/shared/src/commonMain/composeResources/files/sing-box.schema.json', import.meta.url)))
test('校验真正的 eBPF/TUN 分支，缺失、重复和旧结构均失败', () => {
  checkEbpfSchema(source)
  for (const mutate of [
    schema => { delete schema.$defs.Inbound },
    schema => { schema.$defs.Inbound.oneOf = [] },
    schema => { schema.$defs.Inbound.oneOf.push(schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'ebpf')) },
    schema => { schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'ebpf').properties.mode = {} },
    schema => { delete schema.$defs.EBPFLocalOptions.properties.data_plane },
    schema => { schema.$defs.EBPFLocalOptions.properties.data_plane.enum = ['cgroup', 'tc'] },
    schema => { delete schema.$defs.EBPFSharedOptions.properties.allow_default_upstream_interface },
    schema => { schema.$defs.EBPFSharedOptions.properties.allow_default_upstream_interface.type = 'string' },
    schema => { schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'ebpf').properties.shared.$ref = '#/$defs/Missing' },
    schema => { schema.$defs.EBPFLocalOptions.properties.dns_mode.enum = ['hijack', 'off'] },
    schema => { schema.$defs.EBPFSharedOptions.properties.enabled.type = 'integer' },
    schema => { schema.$defs.Inbound.oneOf = schema.$defs.Inbound.oneOf.filter(branch => branch.properties?.type?.const !== 'tun') },
    schema => { schema.$defs.Inbound.oneOf.push(schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'tun')) },
    schema => { schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'tun').properties.dns_mode.enum = ['off', 'hijack'] },
    schema => { schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'tun').properties.auto_redirect.type = 'string' },
    schema => { schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === 'tun').properties.stack = {} },
  ]) {
    const schema = structuredClone(source)
    mutate(schema)
    assert.throws(() => checkEbpfSchema(schema))
  }
})

test('删除实际入站分支依赖的任一原生字段都会阻止资源更新', () => {
  // 独立列出 NetProxy 依赖的字段，不从待更新的上游 Schema 推导必填项。
  const requiredFields = {
    ebpf: ['tag', 'network', 'udp_timeout', 'tc_priority', 'local', 'shared'],
    tun: [
      'tag', 'interface_name', 'address', 'dns_mode', 'dns_address', 'auto_route', 'auto_redirect',
      'mtu', 'strict_route', 'udp_timeout', 'route_address', 'route_address_set', 'route_exclude_address',
      'route_exclude_address_set', 'include_interface', 'exclude_interface', 'include_uid',
      'include_uid_range', 'exclude_uid', 'exclude_uid_range', 'include_android_user', 'include_package',
      'exclude_package', 'include_mac_address', 'exclude_mac_address', 'auto_redirect_input_mark',
      'auto_redirect_output_mark', 'auto_redirect_reset_mark', 'auto_redirect_nfqueue',
      'iproute2_table_index', 'iproute2_rule_index',
    ],
    EBPFLocalOptions: [
      'enabled', 'data_plane', 'cgroup_path', 'dns_mode', 'ipv6', 'bypass_private_address',
      'bypass_port', 'bypass_port_range', 'bypass_rule_set', 'bypass_exclude', 'include_uid',
      'include_uid_range', 'exclude_uid', 'exclude_uid_range', 'include_android_user',
      'include_package', 'exclude_package',
    ],
    EBPFSharedOptions: [
      'enabled', 'allow_default_upstream_interface', 'data_plane', 'interface', 'dns_mode', 'ipv6',
      'bypass_private_address', 'bypass_port', 'bypass_port_range', 'bypass_rule_set', 'bypass_exclude',
      'include_source_cidr', 'exclude_source_cidr', 'include_mac_address', 'exclude_mac_address',
    ],
  }
  for (const [name, keys] of Object.entries(requiredFields)) {
    for (const key of keys) {
      const schema = structuredClone(source)
      const properties = schema.$defs[name]?.properties
        ?? schema.$defs.Inbound.oneOf.find(branch => branch.properties?.type?.const === name).properties
      assert.ok(Object.hasOwn(properties, key), `${name}.${key} 未出现在测试 Schema 中`)
      delete properties[key]
      assert.throws(() => checkEbpfSchema(schema), undefined, `${name}.${key}`)
    }
  }
})

test('上游新增的可选字段不改变 NetProxy 入站契约', () => {
  const schema = structuredClone(source)
  const local = schema.$defs.EBPFLocalOptions.properties
  local.netns_filter ??= { type: 'object' }
  checkEbpfSchema(schema)
  delete local.netns_filter
  checkEbpfSchema(schema)
})
