package com.fanjv.netproxy.core.config

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

enum class ReleasePackage(val platform: String, val suffix: String) {
    Windows("windows", "windows_x64.msi"),
    Debian("linux", "linux_amd64.deb"),
    Rpm("linux", "linux_amd64.rpm"),
    Android("android", "android_arm64.zip"),
}

@Serializable
private data class GitHubRelease(
    val tag_name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>,
)

@Serializable
internal data class ReleaseAsset(val name: String, val size: Long, val digest: String? = null)

private const val repository = "NetProxy-Project/NetProxy"
private val json = Json { ignoreUnknownKeys = true }
private val client by lazy {
    OkHttpClient.Builder().followSslRedirects(false).readTimeout(30, TimeUnit.SECONDS).build()
}

// 通道由用户选定。管理 API 不提供下载地址，也不决定安装包的校验值。
internal fun releaseAsset(metadata: String, release: OfficialRelease, target: ReleasePackage): ReleaseAsset {
    val published = json.decodeFromString<GitHubRelease>(metadata)
    val nightly = release.channel == UpdateChannel.Nightly
    require(!published.draft && published.prerelease == nightly && published.tag_name == release.downloadTag)
    val pattern = if (nightly) Regex("""v\d+\.\d+\.\d+(-[a-zA-Z0-9.-]+)?""") else Regex("""v\d+\.\d+\.\d+""")
    require(release.tag.matches(pattern) && release.build > 0)
    val name = "NetProxy_${release.tag}_${release.build}_${target.suffix}"
    return published.assets.single { it.name == name }.also {
        require(it.size in 1..512L * 1024 * 1024 && it.digest.orEmpty().matches(Regex("sha256:[0-9a-f]{64}")))
    }
}

internal suspend fun ReleaseAsset.copyVerified(input: InputStream, output: OutputStream, progress: (Int) -> Unit) {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    var last = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= size)
        hash.update(buffer, 0, count)
        output.write(buffer, 0, count)
        val percent = (total * 100 / size).toInt()
        if (percent > last && percent < 100) {
            last = percent
            progress(percent)
        }
    }
    require(total == size && digest == "sha256:" + hash.digest().toHexString())
    progress(100)
}

private suspend fun <T> fetch(url: String, read: suspend (ResponseBody) -> T): T {
    currentCoroutineContext().ensureActive()
    val request = Request.Builder().url(url).build()
    return client.newCall(request).execute().use { response ->
        check(response.code == 200 && response.request.url.isHttps)
        read(response.body)
    }
}

suspend fun downloadRelease(
    release: OfficialRelease,
    target: ReleasePackage,
    directory: File,
    progress: (Int) -> Unit,
    deliver: suspend (File) -> Unit,
) = withContext(Dispatchers.IO) {
    val endpoint = if (release.channel == UpdateChannel.Nightly) "tags/nightly" else "latest"
    val asset = fetch("https://api.github.com/repos/$repository/releases/$endpoint") { body ->
        require(!body.source().request(512 * 1024L))
        releaseAsset(body.string(), release, target)
    }
    // 私有临时目录避免执行同名旧包；安装器接手后仍需读取文件。
    val folder = java.nio.file.Files.createTempDirectory(directory.toPath(), "NetProxy-").toFile()
    val file = File(folder, asset.name)
    var delivered = false
    try {
        fetch("https://github.com/$repository/releases/download/${release.downloadTag}/${asset.name}") { body ->
            file.outputStream().use { output -> asset.copyVerified(body.byteStream(), output, progress) }
        }
        currentCoroutineContext().ensureActive()
        deliver(file)
        delivered = true
    } finally {
        if (!delivered || target == ReleasePackage.Android) {
            file.delete()
            folder.delete()
        }
    }
}
