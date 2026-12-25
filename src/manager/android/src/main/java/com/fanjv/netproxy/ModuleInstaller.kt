package com.fanjv.netproxy

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.config.ReleasePackage
import com.fanjv.netproxy.core.config.downloadRelease
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ZIP = "application/zip"
private const val MAGISK = "com.topjohnwu.magisk"

internal fun ComponentActivity.moduleInstaller(): ReleaseInstaller? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return ReleaseInstaller("android") { release, progress ->
        downloadRelease(release, ReleasePackage.Android, cacheDir, progress) { file ->
            val uri = contentResolver.saveModule(file)
            try {
                val request = packageManager.moduleInstallIntent(uri) ?: return@downloadRelease
                withContext(Dispatchers.Main.immediate) {
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startActivity(request)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                // 管理器被隐藏、卸载或系统拒绝跳转时，已发布的 ZIP 仍可手动安装。
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun ContentResolver.saveModule(file: File): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, file.name)
        put(MediaStore.Downloads.MIME_TYPE, ZIP)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = checkNotNull(insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(openOutputStream(uri)).use { output ->
            file.inputStream().use { it.copyTo(output) }
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        check(update(uri, values, null, null) == 1)
        return uri
    } catch (e: Exception) {
        delete(uri, null, null)
        throw e
    }
}

internal fun PackageManager.moduleInstallIntent(uri: Uri): Intent? {
    val targets = buildList {
        for (pkg in listOf("me.weishu.kernelsu", "me.bmax.apatch")) {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, ZIP).setPackage(pkg)
            val component = view.resolveActivity(this@moduleInstallIntent) ?: continue
            if (component.packageName == pkg) add(view.setComponent(component))
        }
        // Magisk 使用专用安装请求，由它自己确认外部来源。URI 在 extra 中，需用 ClipData 授权。
        getLaunchIntentForPackage(MAGISK)?.component?.let { entry ->
            add(Intent("com.topjohnwu.magisk.intent.FLASH").setComponent(entry)
                .putExtra("flash_action", "flash").putExtra("flash_uri", uri.toString()))
        }
    }
    val first = targets.firstOrNull() ?: return null
    for (target in targets) {
        target.clipData = ClipData.newRawUri(null, uri)
        // 替换 NetProxy APK 时系统可能清空当前任务，安装器应留在自己的任务中。
        target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return if (targets.size == 1) first else Intent.createChooser(first, null)
        .putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).toTypedArray())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
