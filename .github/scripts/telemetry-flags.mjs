import { readFileSync } from 'node:fs'

const { NETPROXY_TELEMETRY_REQUIRED, POSTHOG_PROJECT_TOKEN: token, POSTHOG_HOST: host, GITHUB_REF } = process.env
if (NETPROXY_TELEMETRY_REQUIRED === '1') {
  const { singBox } = JSON.parse(readFileSync(new URL('../resources.json', import.meta.url)))
  if (!/^phc_[A-Za-z0-9_]{1,252}$/.test(token) ||
      !['https://us.i.posthog.com', 'https://eu.i.posthog.com'].includes(host) ||
      !/^v[0-9][A-Za-z0-9.+_-]{0,62}$/.test(singBox.currentVersion)) {
    throw new Error('请检查 PostHog 项目接入参数和内核版本')
  }
  const fields = {
    ProjectToken: token,
    IngestionHost: host,
    Channel: GITHUB_REF?.startsWith('refs/tags/v') ? 'release' : 'nightly',
    CoreVersion: singBox.currentVersion,
  }
  const pkg = 'github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/telemetry'
  process.stdout.write(Object.entries(fields).map(([key, value]) => `-X ${pkg}.${key}=${value}`).join(' '))
}
