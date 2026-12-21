import { expect, test } from 'vitest'
import { apiReference } from './api-reference.mjs'

test('API 模型页同时展示对象字段表和可空的内存百分比', () => {
  const page = { src: '<!-- api:models -->' }
  apiReference({ core: { ruler: { before: (_, __, expand) => expand(page) } } })
  expect(page.src).toContain('## CoreMemoryPercent\n\nnumber 或 null ≥ 0')
  expect(page.src).toContain('缺少有效采样或总内存时为 null')
  expect(page.src).toContain('| `memory_percent` | [CoreMemoryPercent](/api/models#corememorypercent)')
})
