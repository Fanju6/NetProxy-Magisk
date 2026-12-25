package com.fanjv.netproxy

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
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
}
