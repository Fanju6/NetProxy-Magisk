import { readFile } from "node:fs/promises"
import { pathToFileURL } from "node:url"

import { extractReleaseNotes, normalizeVersion } from "./extract-release-notes.mjs"

export function validateRelease({ tag, versionFile, changelog }) {
  if (!/^v\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/u.test(tag ?? "")) {
    throw new Error(`发布 tag 必须为 v<版本号>：${tag || "(空)"}`)
  }

  const version = normalizeVersion(tag)
  const moduleVersion = `v${versionFile.trim()}`
  if (moduleVersion !== `v${version}`) {
    throw new Error(`项目版本 ${moduleVersion} 与发布 tag ${tag} 不一致`)
  }

  const notes = extractReleaseNotes(changelog, version)
  return { version, notes }
}

async function main() {
  const [, , versionFilePath, changelogPath, tag] = process.argv
  if (!versionFilePath || !changelogPath || !tag) {
    throw new Error("用法: node release-preflight.mjs <VERSION> <changelog> <tag>")
  }

  const [versionFile, changelog] = await Promise.all([
    readFile(versionFilePath, "utf8"),
    readFile(changelogPath, "utf8"),
  ])
  const result = validateRelease({ tag, versionFile, changelog })
  console.log(`发布预检通过: v${result.version}`)
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((error) => {
    console.error(error instanceof Error ? error.message : String(error))
    process.exitCode = 1
  })
}
