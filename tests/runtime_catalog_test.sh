#!/usr/bin/env sh
set -eu

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DAEMON="${1:-$ROOT/src/packaging/android/bin/netproxyd}"
TMP_ROOT="$(mktemp -d)"
trap 'rm -rf "$TMP_ROOT"' EXIT INT TERM
export NETPROXY_STATE_DIR="$TMP_ROOT/state"

MODDIR="$ROOT/src/defaults"
TEST_MODULE="$TMP_ROOT/module"
MODULE_JSON="$TEST_MODULE/config/netproxy.json"
CATALOG_DIR="$TEST_MODULE/data/catalog"
SINGBOX_DIR="$MODDIR/config/singbox"
MIXED_INBOUND_FILE="$SINGBOX_DIR/config.json"
SUBSCRIPTION_UPDATE_SOURCE="$ROOT/src/netproxyd/internal/subscription/update.go"

mkdir -p "$TEST_MODULE/config/singbox" "$CATALOG_DIR/default" "$CATALOG_DIR/secondary" "$CATALOG_DIR/staging"
cp "$MODDIR/config/netproxy.json" "$MODULE_JSON"
chmod 600 "$MODULE_JSON"
cp "$MODDIR/config/schema.json" "$TEST_MODULE/config/"
cp "$MODDIR/inbound/android.json" "$TEST_MODULE/config/singbox/inbound.json"
mkdir -p "$TEST_MODULE/config/singbox" "$TEST_MODULE/runtime"
cp "$SINGBOX_DIR/config.json" "$TEST_MODULE/config/singbox/config.json"
printf '%s\n' '{"inbounds":[],"providers":[],"outbounds":[]}' > "$TEST_MODULE/runtime/config.json"
cp "$MODDIR/data/catalog/default/meta.json" "$CATALOG_DIR/default/meta.json"
cp "$MODDIR/data/catalog/default/meta.json" "$CATALOG_DIR/secondary/meta.json"
sed -i 's/"node_count": 0/"node_count": 1/' "$CATALOG_DIR/default/meta.json" "$CATALOG_DIR/secondary/meta.json"
sed -i 's/"id": "default"/"id": "secondary"/; s/"name": "default"/"name": "备用配置"/' "$CATALOG_DIR/secondary/meta.json"

printf '%s\n' '{"outbounds":[{"type":"socks","tag":"SOCKS","server":"example.com","server_port":1080}]}' \
  > "$CATALOG_DIR/default/provider.json"
printf '%s\n' '{"outbounds":[{"type":"http","tag":"HTTP","server":"example.net","server_port":8080}]}' \
  > "$CATALOG_DIR/secondary/provider.json"

PORT="$(node -e 'const s = require("node:net").createServer().listen(0, "127.0.0.1", () => { console.log(s.address().port); s.close() })')"
(umask 077; node -e 'const fs=require("node:fs"),p=process.argv[1],c=JSON.parse(fs.readFileSync(p));c.api.listen="127.0.0.1:"+process.argv[2];c.api.secret="test-local-only";fs.writeFileSync(p,JSON.stringify(c)+"\n")' "$MODULE_JSON" "$PORT")
export NETPROXY_HOME="$TEST_MODULE"
"$DAEMON" &
DAEMON_PID=$!
export DAEMON_PID
trap 'kill "$DAEMON_PID" 2>/dev/null || true; wait "$DAEMON_PID" || true; rm -rf "$TMP_ROOT"' EXIT INT TERM
for i in $(seq 1 100); do
  [ -s "$NETPROXY_STATE_DIR/daemon.pid.ready" ] && break
  sleep 0.1
done
[ "$(cat "$NETPROXY_STATE_DIR/daemon.pid.ready")" = "$DAEMON_PID" ]
if "$DAEMON" 2>/dev/null; then exit 1; fi
if "$DAEMON" service status 2>/dev/null; then exit 1; fi

node --input-type=module - "$TEST_MODULE" <<'NODE'
import assert from 'node:assert/strict';
import http from 'node:http';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const moduleDir = process.argv[2];
const config = JSON.parse(readFileSync(join(moduleDir,'config/netproxy.json'))).api;
function request(method,path,query={},body) {
  return new Promise((resolve,reject)=>{
    const url = new URL('http://' + config.listen + '/api/v1/' + path);
    url.search = new URLSearchParams(query);
    const req = http.request(url,{method,headers:{
      Authorization:'Bearer '+config.secret,'Content-Type':'application/json'
    }},res=>{
      let text='';
      res.setEncoding('utf8');
      res.on('data',chunk=>text+=chunk);
      res.on('end',()=>{try{resolve(JSON.parse(text))}catch(err){reject(err)}});
    });
    req.on('error',reject);
    req.end(JSON.stringify(body));
  });
}
async function get(path,query){
  const response=await request('GET',path,query);
  assert.equal(response.schema,1);
  assert.equal(response.ok,true,response.message);
  return response.data;
}
const groups=await get('catalog/groups');
for(const [id,tag] of [['default','default'],['secondary','备用配置']]){
  assert.equal(groups.find(g=>g.id===id).runtime_tag,tag);
}
assert.match(JSON.stringify(await get('nodes',{group_id:'default'})),/"tag":"SOCKS"/);
const documents = (await get('configs'));
assert.deepEqual(documents.filter(item => item.category === 'inbound').map(item => item.id),
  ['inbound', 'inbound/backend', 'inbound/root_policy', 'inbound/app', 'inbound/ebpf', 'inbound/tun']);
assert.equal(new Set(documents.map(item => item.id)).size, documents.length);
const modulePath = join(moduleDir, 'config', 'netproxy.json');
const moduleConfig = JSON.parse(readFileSync(modulePath, 'utf8'));
const hostTargets = ['netproxy', 'netproxy/wifi', 'netproxy/auto_start'];
for (const target of hostTargets) {
  const read = (await get(`configs/${encodeURIComponent(target)}`,{}));
  assert.equal(read.target, target);
  assert.equal(read.revision, createHash('sha256').update(read.content).digest('hex'));
  const section = target.split('/')[1];
  assert.deepEqual(JSON.parse(read.content), section ? { [section]: moduleConfig[section] } : moduleConfig);
}
const moduleRead = target => get(`configs/${encodeURIComponent(target)}`,{});
const moduleWrite = (action,target,content,revision) =>
  request(action === 'apply' ? 'PUT' : 'POST', `configs/${encodeURIComponent(target)}${action === 'apply' ? '' : '/validate'}`, {}, {revision,content:JSON.stringify(content)});
const full = (await moduleRead('netproxy'));
const appliedModule = (await moduleWrite('apply', 'netproxy', moduleConfig, full.revision));
assert.equal(appliedModule.ok, true, appliedModule.message);
assert.deepEqual(JSON.parse((await moduleRead('netproxy')).content), moduleConfig);
const wifi = (await moduleRead('netproxy/wifi'));
const autoStart = (await moduleRead('netproxy/auto_start'));
const nextWiFi = { ...moduleConfig.wifi, blacklist: [' Home, Wi-Fi ', 'Office'] };
assert.equal((await moduleWrite('validate', 'netproxy/wifi', { wifi: nextWiFi }, wifi.revision)).ok, true);
assert.deepEqual(JSON.parse((await moduleRead('netproxy/wifi')).content), { wifi: moduleConfig.wifi });
const appliedWiFi = (await moduleWrite('apply', 'netproxy/wifi', { wifi: nextWiFi }, wifi.revision));
assert.equal(appliedWiFi.ok, true, appliedWiFi.message);
assert.equal(appliedWiFi.data.revision, (await moduleRead('netproxy/wifi')).revision);
assert.equal((await moduleRead('netproxy/auto_start')).revision, autoStart.revision);
const wifiRevision = (await moduleRead('netproxy/wifi')).revision;
const appliedAutoStart = (await moduleWrite('apply', 'netproxy/auto_start', { auto_start: true }, autoStart.revision));
assert.equal(appliedAutoStart.ok, true, appliedAutoStart.message);
assert.equal(appliedAutoStart.data.revision, (await moduleRead('netproxy/auto_start')).revision);
assert.equal((await moduleRead('netproxy/wifi')).revision, wifiRevision);
assert.deepEqual(JSON.parse((await moduleRead('netproxy')).content), { ...moduleConfig, auto_start: true, wifi: nextWiFi });
for (const action of ['apply', 'validate']) {
  assert.equal((await moduleWrite(action, 'netproxy/wifi', { wifi: moduleConfig.wifi }, wifi.revision)).code, 'config.conflict');
  assert.equal((await moduleWrite(action, 'netproxy/auto_start', { auto_start: false }, autoStart.revision)).code, 'config.conflict');
  for (const target of hostTargets.slice(1)) {
    const revision = (await moduleRead(target)).revision;
    assert.equal((await moduleWrite(action, target, {}, revision)).ok, false);
    assert.equal((await moduleWrite(action, target, moduleConfig, revision)).ok, false);
  }
}
assert.deepEqual(JSON.parse((await moduleRead('netproxy')).content), { ...moduleConfig, auto_start: true, wifi: nextWiFi });
const stopped = (await get('service'));
assert.equal(stopped.pid, null);
assert.equal(stopped.worker_pid, Number(process.env.DAEMON_PID));
const inboundPath = join(moduleDir, 'config', 'singbox', 'inbound.json');
const template = JSON.parse(readFileSync(inboundPath, 'utf8'));
for (const target of ['inbound', 'inbound/backend', 'inbound/root_policy', 'inbound/app', 'inbound/ebpf', 'inbound/tun']) {
  const document = documents.find(item => item.id === target);
  assert.equal(document.editable, true);
  const read = (await get(`configs/${encodeURIComponent(target)}`,{}));
  assert.equal(read.target, target);
  assert.equal(read.revision, createHash('sha256').update(read.content).digest('hex'));
  const content = JSON.parse(read.content);
  if (target === 'inbound') {
    assert.deepEqual(content, template);
  } else {
    const section = target.split('/')[1];
    assert.deepEqual(Object.keys(content), [section]);
    assert.deepEqual(content[section], template[section]);
  }
}
assert.deepEqual(documents.filter(item => item.category === 'runtime').map(item => item.id),
  ['runtime/config.json']);
for (const target of ['runtime/config.json']) {
  assert.equal(documents.find(item => item.id === target).editable, false);
  (await get(`configs/${encodeURIComponent(target)}`,{}));
  assert.equal((await request('PUT',`configs/${encodeURIComponent(target)}`,{},{content:'{}',revision:'invalid'})).ok, false);
}
for (const target of ['ebpf', 'runtime/ebpf.json', 'inbound/unknown', 'module/selection', 'module/unknown']) {
  assert.equal((await request('GET',`configs/${encodeURIComponent(target)}`,{})).ok, false);
  assert.equal((await request('PUT',`configs/${encodeURIComponent(target)}`,{},{content:'{}',revision:'invalid'})).ok, false);
}
assert.equal((await (await request('GET','tun'))).ok,false);
for (const backend of ['ebpf', 'tun']) {
  template.backend = backend;
  writeFileSync(inboundPath, JSON.stringify(template));
  const status = (await get('service'));
  assert.equal(status.configured_backend, backend);
  assert.equal(status.active_backend, null);
  assert.equal(status.pid, null);
  assert.equal(['stopped', 'failed'].includes(status.state), true);
}
NODE
"$DAEMON" stop
wait "$DAEMON_PID"
trap 'rm -rf "$TMP_ROOT"' EXIT INT TERM
[ ! -e "$NETPROXY_STATE_DIR/daemon.pid" ]
[ ! -e "$NETPROXY_STATE_DIR/daemon.pid.ready" ]


grep -q '"external_controller": "127.0.0.1:9092"' "$SINGBOX_DIR/config.json"
grep -q '"listen": "127.0.0.1"' "$SINGBOX_DIR/config.json"
grep -q '"secret": "NETPROXY"' "$SINGBOX_DIR/config.json"

# mixed 7080 仅供本机订阅下载使用，不得暴露到通配 IPv4/IPv6 地址。
grep -q '"tag": "mixed-in"' "$MIXED_INBOUND_FILE"
grep -q '"listen": "127.0.0.1"' "$MIXED_INBOUND_FILE"
grep -q '"listen_port": 7080' "$MIXED_INBOUND_FILE"
! grep -Eq '"listen"[[:space:]]*:[[:space:]]*"(0\.0\.0\.0|::)"' "$MIXED_INBOUND_FILE"
grep -q 'options.ProxyURL = "http://127.0.0.1:7080"' "$SUBSCRIPTION_UPDATE_SOURCE"
! grep -Eq 'ProxyURL = "http://(0\.0\.0\.0|::):7080"' "$SUBSCRIPTION_UPDATE_SOURCE"

node --test "$ROOT/tests/default_config_test.mjs"

printf '%s\n' "runtime catalog test passed"
