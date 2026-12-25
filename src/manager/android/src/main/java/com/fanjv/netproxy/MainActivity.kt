package com.fanjv.netproxy

import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.config.ReleasePackage
import com.fanjv.netproxy.core.config.downloadRelease
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.rememberNodePicker
import com.fanjv.netproxy.feature.logs.presentation.androidReportActions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_NetProxy)
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val app = (application as NetProxyApplication).container
        setContent {
            val darkMode = isSystemInDarkTheme()
            SideEffect {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkMode
                    isAppearanceLightNavigationBars = !darkMode
                }
            }
            val access = viewModel { HostAccessViewModel(app.moduleEnvironment) }
            access.RefreshOnResume()
            NetProxyApp(
                models = app.viewModelFactory,
                access = access,
                appearance = app.appearance,
                preferences = app.managerPreferences,
                version = BuildConfig.VERSION_NAME,
                installer = remember { moduleInstaller() },
                readConnection = app::readConnection,
                filePicker = { rememberNodePicker(it) },
                reportActions = { androidReportActions(app.logRepository, it) },
            )
        }
    }
    // 模块必须由 Root 管理器安装；仅将完整校验过的 ZIP 发布到系统下载目录。
    private fun moduleInstaller(): ReleaseInstaller? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return ReleaseInstaller("android") { release, progress ->
            downloadRelease(release, ReleasePackage.Android, cacheDir, progress) { file ->
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = checkNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
                try {
                    checkNotNull(contentResolver.openOutputStream(uri)).use { output ->
                        file.inputStream().use { it.copyTo(output) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    check(contentResolver.update(uri, values, null, null) == 1)
                } catch (e: Exception) {
                    contentResolver.delete(uri, null, null)
                    throw e
                }
            }
        }
    }
}
