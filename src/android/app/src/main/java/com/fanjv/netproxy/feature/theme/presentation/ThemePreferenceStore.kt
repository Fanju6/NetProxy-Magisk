package com.fanjv.netproxy.feature.theme.presentation

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fanjv.netproxy.core.ui.theme.AppThemeDefaults

/** 主题偏好的 SharedPreferences 读写适配器。 */
internal class ThemePreferenceStore(
    private val prefs: SharedPreferences
) {
    fun read(): ThemeUiState {
        val miuixMonet = if (prefs.contains("miuix_monet")) {
            prefs.getBoolean("miuix_monet", AppThemeDefaults.miuixMonet)
        } else {
            prefs.getInt("color_mode", 3) in 3..5
        }
        return ThemeUiState(
            miuixMonet = miuixMonet,
            keyColor = prefs.getInt("key_color", AppThemeDefaults.keyColor),
            colorStyle = prefs.getString("color_style", AppThemeDefaults.paletteStyle.name)
                ?: AppThemeDefaults.paletteStyle.name,
            colorSpec = prefs.getString("color_spec", AppThemeDefaults.colorSpec.name)
                ?: AppThemeDefaults.colorSpec.name,
            pageScale = prefs.getFloat("page_scale", 1.0f)
        )
    }

    fun controls() = ThemeControls(read()) { theme ->
        prefs.edit {
            putBoolean("miuix_monet", theme.miuixMonet)
            putInt("key_color", theme.keyColor)
            putString("color_style", theme.colorStyle)
            putString("color_spec", theme.colorSpec)
            putFloat("page_scale", theme.pageScale)
        }
    }
}
