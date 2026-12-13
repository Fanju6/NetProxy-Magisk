import assert from 'node:assert/strict'
import { cpSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import test from 'node:test'

import {
  ANDROID_DEPENDENCIES,
  compareVersions,
  isStableVersion,
  parseCatalogVersions,
  parseMavenMetadata,
  selectAutomaticTarget,
  updateAndroidDependencies,
  updateCatalogVersion,
} from './update-android-dependencies.mjs'

test('周更检查只跟踪有效版本键，复合构建共享的版本保持一致', () => {
  const root = new URL('../../', import.meta.url)
  for (const { id, refs } of ANDROID_DEPENDENCIES) {
    const versions = refs.map(({ file, key }) => {
      const value = parseCatalogVersions(readFileSync(new URL(file, root), 'utf8')).get(key)
      assert.ok(isStableVersion(value) || (id === 'miuix' && /^\d+\.\d+\.\d+-rc\d+$/.test(value)),
        `${id}: ${file} 的 ${key} 不是有效的锁定版本`)
      return value
    })
    assert.ok(new Set(versions).size <= 1, `${id}: ${versions.join(' / ')}`)
  }
})

test('版本比较支持语义版本与日期版本', () => {
  assert.equal(compareVersions('1.14.0', '1.13.9'), 1)
  assert.equal(compareVersions('2026.07.00', '2026.06.01'), 1)
  assert.equal(compareVersions('6.1', '6.1.0'), 0)
  assert.equal(isStableVersion('2.4.20-RC'), false)
  assert.equal(isStableVersion('2.4.20'), true)
})

test('自动更新不跨主版本', () => {
  const versions = ['1.13.0', '1.14.2', '2.0.0', '1.15.0-beta01']
  assert.equal(selectAutomaticTarget('1.13.0', versions, 'auto-minor'), '1.14.2')
  assert.equal(selectAutomaticTarget('1.13.0', versions, 'manual'), '1.13.0')
})

test('0.x 依赖只自动接受补丁版本', () => {
  const versions = ['0.9.3', '0.9.5', '0.10.0', '1.0.0']
  assert.equal(selectAutomaticTarget('0.9.3', versions, 'auto-minor'), '0.9.5')
})

test('版本目录只修改 versions 区段中的目标键', () => {
  const input = `[versions]\ncompose-multiplatform = "1.10.0"\n\n[libraries]\nexample = { version = "1.10.0" }\n`
  const output = updateCatalogVersion(input, 'compose-multiplatform', '1.11.0')
  assert.match(output, /compose-multiplatform = "1\.11\.0"/)
  assert.match(output, /example = \{ version = "1\.10\.0" \}/)
  assert.equal(parseCatalogVersions(output).get('compose-multiplatform'), '1.11.0')
})

test('Maven metadata 只提取版本列表', () => {
  const versions = parseMavenMetadata('<metadata><versioning><versions><version>1.0.0</version><version>1.1.0</version></versions></versioning></metadata>')
  assert.deepEqual(versions, ['1.0.0', '1.1.0'])
})

test('Miuix 按 Maven 版本检测同系列 RC，只更新版本目录', async (t) => {
  const rootDir = mkdtempSync(path.join(tmpdir(), 'netproxy-miuix-update-'))
  t.after(() => rmSync(rootDir, { recursive: true, force: true }))
  const main = 'src/android/gradle/libs.versions.toml'
  for (const file of [main, 'src/android/gradle/wrapper/gradle-wrapper.properties',
    'src/android/third_party/scripta/gradle/libs.versions.toml']) {
    const destination = path.join(rootDir, file)
    mkdirSync(path.dirname(destination), { recursive: true })
    cpSync(new URL(`../../${file}`, import.meta.url), destination)
  }
  const file = (name) => path.join(rootDir, name)
  const originalCatalog = updateCatalogVersion(readFileSync(file(main), 'utf8'), 'miuix', '0.9.5-rc03')
  writeFileSync(file(main), originalCatalog)
  let versions = ['0.9.5-rc09', '0.9.5-rc10', '0.9.6-beta01', '0.10.0']
  const fetchImpl = async (url) => {
    assert.ok(!url.includes('api.github.com'))
    if (url === 'https://repo.maven.apache.org/maven2/top/yukonga/miuix/kmp/miuix-glass-android/maven-metadata.xml') {
      return new Response(`<metadata>${versions.map((version) => `<version>${version}</version>`).join('')}</metadata>`)
    }
    return url.includes('services.gradle.org') ? Response.json([]) : new Response('<metadata><version>0.0.1</version></metadata>')
  }

  const report = await updateAndroidDependencies({ rootDir, fetchImpl })
  assert.deepEqual(report.diagnostics, [])
  assert.deepEqual(report.updated.map(({ id, to, files }) => ({ id, to, files })),
    [{ id: 'miuix', to: '0.9.5-rc10', files: [main] }])
  assert.deepEqual(report.manual.map(({ id, latest }) => [id, latest]), [['miuix', '0.10.0']])
  assert.equal(parseCatalogVersions(readFileSync(file(main), 'utf8')).get('miuix'), '0.9.5-rc10')

  versions = ['0.9.5', '0.9.5-rc10']
  const promoted = await updateAndroidDependencies({ rootDir, fetchImpl })
  assert.equal(promoted.updated[0]?.to, '0.9.5')

  versions = ['0.9.5', '0.9.6-rc01']
  const stable = await updateAndroidDependencies({ rootDir, fetchImpl })
  assert.deepEqual(stable.updated, [])
  assert.deepEqual(stable.manual, [])
})
