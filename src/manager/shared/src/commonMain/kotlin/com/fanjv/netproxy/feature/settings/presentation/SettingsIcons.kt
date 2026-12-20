package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContactPage
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.automirrored.rounded.AltRoute

internal fun settingsIcon(icon: SettingsIcon) = when (icon) {
    SettingsIcon.Inbound -> Icons.Rounded.Router
    SettingsIcon.Network -> Icons.Rounded.Wifi
    SettingsIcon.Routing -> Icons.AutoMirrored.Rounded.AltRoute
    SettingsIcon.Kernel -> Icons.Rounded.Memory
    SettingsIcon.Power -> Icons.Rounded.PowerSettingsNew
    SettingsIcon.Theme -> Icons.Rounded.Palette
    SettingsIcon.Logs -> Icons.Rounded.BugReport
    SettingsIcon.About -> Icons.Rounded.ContactPage
}
