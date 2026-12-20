package com.fanjv.netproxy.core.editor.find

import androidx.compose.runtime.Composable
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.common_cancel
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.symbol.toImageVector

internal actual fun editorSearchArrow(up: Boolean) =
    (if (up) MiuixIcons.Symbol.ExpandLess else MiuixIcons.Symbol.ExpandMore1).toImageVector()

@Composable
internal actual fun editorCancelLabel(): String = stringResource(Res.string.common_cancel)
