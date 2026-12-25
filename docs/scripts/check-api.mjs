import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, readdirSync, rmSync } from 'node:fs'
import { isIPv4 } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import Ajv from 'ajv/dist/2020.js'

const spec = JSON.parse(readFileSync(new URL('../public/openapi.json', import.meta.url)))
assert.match(spec.openapi, /^3\.1\.\d+$/)
assert.deepEqual(spec.security, [{ bearerAuth: [] }, {}])
assert.equal(spec.components.securitySchemes.bearerAuth.scheme, 'bearer')
const ajv = new Ajv({ strictTypes: false, strictRequired: false })
ajv.addFormat('ipv4', isIPv4)
const validators = new Map()
function validate(schema, example, name) {
  let check = validators.get(schema)
  if (!check) {
    // Resolve OpenAPI component references as local JSON Schema references.
    check = ajv.compile({ ...schema, components: spec.components })
    validators.set(schema, check)
  }
  assert(check(example), name + ': ' + ajv.errorsText(check.errors))
}
ajv.addKeyword('components')
const ids = new Set()
const events = spec.paths['/events'].get['x-sse-events']
const error = spec.components.responses.Error.content['application/json']
validate(error.schema, error.example, 'error')
for (const [path, methods] of Object.entries(spec.paths)) {
  for (const [method, op] of Object.entries(methods)) {
    const id = op.operationId
    assert(id && !ids.has(id) && op.summary && op.tags.length && !op.security, path)
    ids.add(id)
    assert.equal(op.responses.default.$ref, '#/components/responses/Error')
    const params = op.parameters.filter(p => p.in === 'path')
    assert.deepEqual(params.map(p => p.name), [...path.matchAll(/{(\w+)}/g)].map(m => m[1]))
    for (const p of op.parameters) validate(p.schema, p.example, id + '.' + p.name)
    const body = op.requestBody?.content['application/json']
    if (body) validate(body.schema, body.example, id + ' request')
    for (const [status, response] of Object.entries(op.responses)) {
      if (status === 'default') continue
      const json = response.content['application/json']
      if (json) validate(json.schema, json.example, id + ' response')
      else assert(['image/png','application/gzip','text/event-stream'].includes(Object.keys(response.content)[0]))
    }
    assert(['get','put','post','patch','delete'].includes(method))
  }
}
for (const [key, event] of Object.entries(events)) validate(event.schema, event.example, key)
console.log('OpenAPI: %d operations, %d events', ids.size, Object.keys(events).length)

const fullSuite = process.argv.includes('--go-all')
if (fullSuite || process.argv.includes('--go')) {
  const dir = mkdtempSync(join(tmpdir(), 'netproxy-contract-'))
  try {
    const args = fullSuite ? ['./...'] : ['./internal/httpapi', '-count=1', '-run', '^Test(Public|Resources|Policy)']
    execFileSync('go', ['test', ...args], {
      cwd: fileURLToPath(new URL('../../src/netproxyd/', import.meta.url)),
      env: { ...process.env, NETPROXY_CONTRACT_DIR: dir }, stdio: 'inherit'
    })
    const seen = new Set()
    const frames = new Set()
    for (const file of readdirSync(dir)) {
      const { pattern, query, status, body, event, response } = JSON.parse(readFileSync(join(dir, file)))
      const [method, path] = pattern.split(' /api/v1')
      const op = spec.paths[path]?.[method.toLowerCase()]
      assert(op, pattern)
      if (event) {
        validate(events[event].schema, response, event)
        frames.add(event)
      } else if (status >= 400) {
        validate(error.schema, response, pattern)
      } else {
        const params = op.parameters.filter(p => p.in === 'query')
        for (const key of Object.keys(query)) assert(params.some(p => p.name === key), pattern + ' unexpected ' + key)
        for (const p of params) if (p.required) assert(query[p.name]?.length, pattern + ' missing ' + p.name)
        if (op.requestBody?.required) assert(body, pattern + ' missing body')
        if (body && (op.requestBody || Object.keys(body).length)) validate(op.requestBody.content['application/json'].schema, body, pattern)
        const media = op.responses[status]?.content['application/json']
        assert(media, pattern + ' ' + status)
        validate(media.schema, response, pattern)
        seen.add(op.operationId)
      }
    }
    assert.deepEqual(frames, new Set(Object.keys(events)))
    // Device/core operations and binary downloads need separate integration fixtures.
    const external = new Set(['startService', 'restartService', 'reloadService', 'checkService',
      'measureDelay', 'listWifi', 'getIcon', 'checkEbpf', 'exportDiagnostics'])
    external.add(spec.paths['/events'].get.operationId)
    for (const id of ids) assert(seen.has(id) || external.has(id), 'missing response fixture for ' + id)
    console.log('Validated actual Go HTTP responses for %d operations and %d SSE event types', seen.size, frames.size)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}
