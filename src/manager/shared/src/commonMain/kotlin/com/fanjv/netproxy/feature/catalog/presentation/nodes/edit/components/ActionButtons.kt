package com.fanjv.netproxy.feature.catalog.presentation.nodes.edit.components

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import com.fanjv.netproxy.shared.resources.*
import top.yukonga.miuix.kmp.basic.Icon
import com.fanjv.netproxy.core.ui.component.AppBarButton as IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/** 编辑页保存动作按钮。 */
@Composable
internal fun ActionButtons(onSave: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onSave, enabled = enabled) {
        Icon(
            imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
            contentDescription = stringResource(Res.string.save_text),
            tint = colorScheme.onSurface
        )
    }
}



