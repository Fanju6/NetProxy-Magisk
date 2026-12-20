import { readFileSync } from 'node:fs'

const spec = JSON.parse(readFileSync(new URL('../public/openapi.json', import.meta.url)))
const models = spec.components.schemas
const code = value => '`' + value + '`'
const block = value => '\n```json\n' + JSON.stringify(value, null, 2) + '\n```\n'

function type(schema) {
  if (schema.$ref) {
    const name = schema.$ref.split('/').pop()
    return '[' + name + '](/api/models#' + name.toLowerCase() + ')'
  }
  if (schema.items) return type(schema.items) + '[]'
  if (schema.anyOf) return schema.anyOf.map(type).join(' 或 ')
  if (schema.enum) return schema.enum.map(code).join(' / ')
  if ('const' in schema) return code(schema.const)
  const valueType = Array.isArray(schema.type) ? schema.type.join(' 或 ') : schema.type
  return [valueType ?? 'JSON', schema.minimum != null ? '≥ ' + schema.minimum : '',
    schema.maximum != null ? '≤ ' + schema.maximum : '', schema.pattern ? code(schema.pattern) : ''].filter(Boolean).join(' ')
}

function operation(path, method, op) {
  let url = path
  const query = new URLSearchParams()
  const rows = []
  for (const p of op.parameters) {
    if (p.in === 'path') url = url.replace('{' + p.name + '}', encodeURIComponent(p.example))
    else query.set(p.name, String(p.example))
    rows.push([code(p.name), p.in, type(p.schema), p.required ? '是' : '否', p.description])
  }
  if (query.size) url += '?' + query
  const body = op.requestBody?.content['application/json']
  if (body) rows.push(['JSON', 'body', type(body.schema), op.requestBody.required ? '是' : '否', 'application/json'])
  const lines = ['### ' + op.summary + ' {#' + op.operationId + '}', '', code(method.toUpperCase() + ' ' + path), '']
  if (rows.length) lines.push('| 参数 | 位置 | 类型 | 必填 | 说明 |','|---|---|---|---|---|', ...rows.map(row => '| ' + row.join(' | ') + ' |'), '')
  const args = ['curl -X ' + method.toUpperCase() + ' "$NETPROXY_API' + url + '"', '-H "Authorization: Bearer $NETPROXY_TOKEN"']
  if (body) args.push('-H "Content-Type: application/json"', "--data '" + JSON.stringify(body.example) + "'")
  if (op.operationId === 'subscribe') args.push('-N')
  if (op.operationId === 'getIcon') args.push('-o icon.png')
  if (op.operationId === 'exportDiagnostics') args.push('-o diagnostics.tar.gz')
  lines.push('```bash', args.join(' '), '```', '')
  for (const [status, response] of Object.entries(op.responses)) {
    if (!response.content) continue
    const [mime, media] = Object.entries(response.content)[0]
    lines.push('**' + status + '** · ' + code(mime))
    if (media.example) lines.push(' · data：' + type(media.schema.properties.data), block(media.example))
  }
  return lines.join('\n')
}

function reference() {
  const groups = new Map()
  for (const [path, methods] of Object.entries(spec.paths)) {
    for (const [method, op] of Object.entries(methods)) {
      const tag = op.tags[0]
      if (!groups.has(tag)) groups.set(tag, [])
      groups.get(tag).push(operation(path, method, op))
    }
  }
  return [...groups].map(([tag, entries]) => ['## ' + tag, ...entries].join('\n\n')).join('\n\n')
}

function modelTables() {
  return Object.entries(models).sort(([a],[b]) => a.localeCompare(b)).map(([name, schema]) => {
    const title = '## ' + name + '\n\n'
    if (!schema.properties) return title + [type(schema), schema.description].filter(Boolean).join('\n\n')
    const rows = Object.entries(schema.properties).map(([key, field]) =>
      '| ' + [code(key), type(field), schema.required?.includes(key) ? '是' : '否', field.description || ''].join(' | ') + ' |')
    return title + ['| 字段 | 类型 | 必填 | 说明 |', '|---|---|---|---|', ...rows].join('\n')
  }).join('\n\n')
}

const sections = {
  reference,
  models: modelTables,
  errors: () => Object.entries(spec['x-error-codes']).map(([status, codes]) =>
    '## ' + (status === 'domain' ? '其他领域诊断' : status) + '\n\n' + codes.map(code).join('、')).join('\n\n'),
  events: () => Object.entries(spec.paths['/events'].get['x-sse-events']).map(([name, frame]) =>
    '## ' + name + '\n\n数据：' + type(frame.schema.oneOf[0].properties.data) +
    '\n\n```text\nevent: ' + name + '\ndata: ' + JSON.stringify(frame.example) + '\n\n```').join('\n\n')
}

// Expand before Markdown parsing so headings, anchors and search work without client JS.
export function apiReference(md) {
  md.core.ruler.before('normalize', 'netproxy-api', state => {
    state.src = state.src.replace(/<!-- api:(\w+) -->/g, (_, section) => sections[section]())
  })
}
