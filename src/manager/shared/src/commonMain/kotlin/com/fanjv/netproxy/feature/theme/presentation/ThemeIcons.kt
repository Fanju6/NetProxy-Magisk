package com.fanjv.netproxy.feature.theme.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Wallpaper

internal fun themeIcon(icon: ThemeIcon) = when (icon) {
    ThemeIcon.Wallpaper -> Icons.Rounded.Wallpaper
    ThemeIcon.Colorize -> Icons.Rounded.Colorize
    ThemeIcon.Style -> Icons.Rounded.Style
    ThemeIcon.Palette -> Icons.Rounded.Palette
    ThemeIcon.AspectRatio -> Icons.Rounded.AspectRatio
}
