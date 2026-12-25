package com.fanjv.netproxy.core.config

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReleaseDownloadTest {
    private val release = OfficialRelease("Module v9.1.0", 1235)
    private val digest = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private fun metadata(name: String) = """
        {"tag_name":"v9.1.0","prerelease":false,"draft":false,"assets":[
         {"name":"unrelated","size":123},
         {"name":"$name","size":3,"digest":"$digest","browser_download_url":"http://example.invalid/"}]}
    """.trimIndent()

    @Test fun onlyOfficialStableAssetForRequestedBuildAndPlatform() {
        for (target in ReleasePackage.entries) {
            val name = "NetProxy_v9.1.0_1235_${target.suffix}"
            val published = metadata(name)
            assertEquals(name, releaseAsset(published, release, target).name)
            for (bad in listOf(
                published.replace("false", "true"), published.replace("v9.1.0", "v9.0.0"),
                published.replace("1235", "1236"), published.replace(digest, ""),
                published.replace(target.suffix, "other.zip"), published.replace(name, "../$name"),
                published.replace("\"size\":3", "\"size\":999999999"),
            )) {
                assertFailsWith<Exception> { releaseAsset(bad, release, target) }
            }
        }
    }

    @Test fun nightlyUsesFixedTagAndExactVersionedPackage() {
        val nightly = OfficialRelease("Module v9.1.0-beta.1", 1236, UpdateChannel.Nightly)
        assertEquals("nightly", nightly.downloadTag)
        assertEquals("v9.1.0-beta.1 (#1236)", nightly.displayVersion)
        for (target in ReleasePackage.entries) {
            val name = "NetProxy_v9.1.0-beta.1_1236_${target.suffix}"
            val published = metadata(name)
                .replaceFirst("v9.1.0", "nightly")
                .replaceFirst("false", "true")
            assertEquals(name, releaseAsset(published, nightly, target).name)
            for (bad in listOf(
                published.replace("nightly", "v9.1.0-beta.1"),
                published.replace("1236", "1237"), published.replace("true", "false"),
                published.replace("false", "true"), published.replace(digest, ""),
            )) assertFailsWith<Exception> { releaseAsset(bad, nightly, target) }
            assertFailsWith<Exception> { releaseAsset(published, release, target) }
            assertFailsWith<Exception> { releaseAsset(metadata(name), nightly, target) }
        }
    }

    @Test fun selectedChannelSurvivesReopeningAndDefaultsToStable() {
        val store = mutableMapOf<String, Int>()
        fun open() = ManagerPreferences({ key, default -> store[key] ?: default }, store::set)
        assertEquals(UpdateChannel.Stable, open().updateChannel)
        open().updateChannel = UpdateChannel.Nightly
        assertEquals(UpdateChannel.Nightly, open().updateChannel)
        open().updateChannel = UpdateChannel.Stable
        assertEquals(UpdateChannel.Stable, open().updateChannel)
    }

    @Test fun onlyCompleteVerifiedContentReaches100Percent() = runBlocking {
        val asset = ReleaseAsset("fixture", 3, digest)
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        for (bad in listOf("ab", "abcd", "xyz")) {
            assertFailsWith<IllegalArgumentException> {
                asset.copyVerified(bad.byteInputStream(), out, progress::add)
            }
        }
        assertTrue(100 !in progress)
        out.reset()
        asset.copyVerified("abc".byteInputStream(), out, progress::add)
        assertEquals("abc", out.toString())
        assertEquals(100, progress.last())
    }

    @Test fun windowsInstallerOpensVerifiedMsiOutsideManagerDirectory() {
        val msi = File("更新包 & files/NetProxy_v9.1.0_1235_windows_x64.msi").absoluteFile
        val root = File("Windows").absoluteFile
        val installer = WindowsInstaller(msi, root.path)
        assertEquals(File(root, "System32/msiexec.exe").path, installer.installer)
        assertEquals("/i \"${msi.path}\" /norestart", installer.arguments)
        assertEquals(msi.parent, installer.directory)
    }

    @Test fun cancellationStopsAtNextChunk() = runBlocking {
        val input = object : InputStream() {
            override fun read() = 'a'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b[off] = read().toByte()
                return 1
            }
        }
        val out = ByteArrayOutputStream()
        assertFailsWith<CancellationException> {
            coroutineScope {
                ReleaseAsset("fixture", 3, digest).copyVerified(input, out) { cancel() }
            }
        }
        assertEquals(1, out.size())
    }
}
