import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const { androidGo: { ndkVersion, androidApi } } = JSON.parse(
  readFileSync(new URL('../resources.json', import.meta.url))
)
const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT
// GitHub runners may export ANDROID_NDK_HOME for a different preinstalled NDK.
const ndk = sdk && (process.env.GITHUB_ACTIONS || !process.env.ANDROID_NDK_HOME)
  ? join(sdk, 'ndk', ndkVersion)
  : process.env.ANDROID_NDK_HOME
if (!ndk) throw new Error('请设置 ANDROID_HOME 或 ANDROID_NDK_HOME')
if (!existsSync(ndk) && process.env.GITHUB_ACTIONS && sdk) {
  execFileSync(join(sdk, 'cmdline-tools/latest/bin/sdkmanager'), [`ndk;${ndkVersion}`], {
    stdio: ['inherit', 2, 2]
  })
}
const properties = readFileSync(join(ndk, 'source.properties'), 'utf8')
if (properties.match(/^Pkg\.Revision\s*=\s*(\S+)/m)?.[1] !== ndkVersion) {
  throw new Error(`需要 Android NDK ${ndkVersion}`)
}
const host = { win32: 'windows', darwin: 'darwin', linux: 'linux' }[process.platform]
const bin = join(ndk, 'toolchains/llvm/prebuilt', host + '-x86_64', 'bin')
const target = 'aarch64-linux-android' + androidApi
const compiler = join(bin, host === 'windows' ? 'clang.exe' : target + '-clang')
if (!existsSync(compiler)) throw new Error(`缺少编译器：${compiler}`)
const cc = compiler.includes(' ') ? '"' + compiler + '"' : compiler
console.log(host === 'windows' ? cc + ' --target=' + target : cc)
