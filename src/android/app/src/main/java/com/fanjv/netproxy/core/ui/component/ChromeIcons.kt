package com.fanjv.netproxy.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.GlobalVpn
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.toImageVector

internal fun chromeIcon(icon: ImageVector): ImageVector = when (icon) {
    Icons.Rounded.Check -> MiuixIcons.Symbol.Ok.toImageVector()
    Icons.Rounded.Share -> MiuixIcons.Symbol.Share.toImageVector()
    Icons.Rounded.Edit -> MiuixIcons.Symbol.Edit.toImageVector()
    Icons.Rounded.ErrorOutline -> MiuixIcons.Symbol.Error1.toImageVector()
    Icons.Rounded.Dashboard -> MiuixIcons.Symbol.GridView.toImageVector()
    Icons.Rounded.Router -> MiuixIcons.Symbol.GlobalVpn.toImageVector()
    Icons.Rounded.CloudSync, Icons.Rounded.RssFeed -> MiuixIcons.Symbol.CloudFill.toImageVector()
    Icons.Rounded.Link -> MiuixIcons.Symbol.Link.toImageVector()
    Icons.Rounded.FileOpen -> MiuixIcons.Symbol.Folder.toImageVector()
    Icons.Rounded.Settings -> MiuixIcons.Symbol.Settings.toImageVector()
    else -> icon
}
