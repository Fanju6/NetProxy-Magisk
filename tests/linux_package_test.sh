#!/usr/bin/env bash
# 文件: tests/linux_package_test.sh
# 功能: 解包验证真实宿主、管理 API 与内核配置，不安装服务或接管流量。
# 用法: bash tests/linux_package_test.sh <deb>
# 依赖: dpkg-deb、Node.js、systemd-analyze、Linux
set -euo pipefail
tmp=$(mktemp -d)
trap 'if [ -n "${pid:-}" ]; then kill "$pid" 2>/dev/null || true; wait "$pid" || true; fi; rm -rf "$tmp"' EXIT
dpkg-deb -R "$1" "$tmp"
cd "$tmp"
for script in DEBIAN/{postinst,prerm,postrm}; do sh -n "$script"; test -x "$script"; done
test ! -e DEBIAN/config
test ! -e DEBIAN/templates
grep -q 'mode=install-preserve' DEBIAN/postinst
grep -q 'mode=install-upgrade' DEBIAN/postinst
test -s usr/lib/systemd/system/netproxyd.service
systemd-analyze verify --root="$tmp" --man=no --recursive-errors=no netproxyd.service
test -s usr/share/applications/netproxy.desktop
test -x opt/netproxy/bin/NetProxy
test -f opt/netproxy/lib/NetProxy.png
test -f opt/netproxy/lib/app/libskiko-linux-x64.so
test -d opt/netproxy/lib/runtime
host=opt/netproxy/host
test ! -f "$host/defaults/inbound/android.json"
test ! -f "$host/defaults/inbound/windows.json"
export NETPROXY_HOME="$tmp/home" NETPROXY_STATE_DIR="$tmp/state"
umask 077
mkdir -p home/config
cp "$host/defaults/config/netproxy.json" home/config/netproxy.json
chmod 600 home/config/netproxy.json
cp "$host/defaults/config/schema.json" home/config/
node <<'JS'
const server = require('node:net').createServer().listen(0, '127.0.0.1', () => {
  const fs = require('node:fs'), path = 'home/config/netproxy.json'
  const config = JSON.parse(fs.readFileSync(path))
  config.api = {listen: '127.0.0.1:' + server.address().port, secret: require('node:crypto').randomBytes(24).toString('hex'), allow_origins: []}
  fs.writeFileSync(path, JSON.stringify(config))
  server.close()
})
JS
"$host/bin/netproxyd" &
pid=$!
for i in {1..100}; do [ ! -s state/daemon.pid.ready ] || break; sleep .1; done
test "$(cat state/daemon.pid.ready)" = "$pid"
test ! -e state/connection.json
test "$(stat -c %a home/config/netproxy.json)" = 600
node --input-type=module <<'JS'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'
const {listen,secret} = JSON.parse(readFileSync('home/config/netproxy.json')).api
const get = (path, headers = {Authorization:'Bearer '+secret}) => fetch('http://'+listen+'/api/v1/'+path,{headers})
let ready
for (let attempt = 0; attempt < 100; attempt++) {
  try {
    ready = await get('info')
    if (ready.status === 200) break
  } catch {}
  await new Promise(resolve => setTimeout(resolve, 100))
}
assert.equal(ready?.status, 200, 'management API did not become ready')
assert.equal((await get('info', {})).status, 401)
const {data} = await (await get('info')).json()
assert.equal(data.platform,'linux')
assert.deepEqual(data.capabilities, {inbound_backends:['ebpf','tun'],app_proxy:false,process_proxy:true,network_matching:true,auto_start:true,tun_auto_redirect:true,
  tun_fields:['type','tag','auto_route','strict_route','address','interface_name','mtu','dns_mode','dns_address','udp_timeout','route_address','route_exclude_address','auto_redirect']})
assert.equal((await get('app-policy')).status,404)
assert.ok(Array.isArray((await (await get('apps')).json()).data.users[0].apps))
assert.equal((await get('service')).status,200)
for (const section of ['inbound%2Ftun','inbound%2Febpf','inbound%2Fbackend','inbound%2Fapp','netproxy%2Fapi','netproxy%2Fwifi']) {
  assert.equal((await get('configs/'+section)).status,200)
}
assert.ok(Array.isArray((await (await get('network/wifi')).json()).data.ssids))
assert.equal((await get('configs/netproxy%2Fauto_start')).status,200)
const tun = JSON.parse(readFileSync('home/config/singbox/inbound.json')).tun
assert.ok(tun.auto_route && tun.auto_redirect)
JS
grep -q 'install-' DEBIAN/postinst
"$host/bin/netproxyd" check
test ! -e "$NETPROXY_HOME/data/telemetry/state.json"
kill "$pid"
wait "$pid"
pid=
test ! -e state/connection.json
test ! -e state/daemon.pid.ready
