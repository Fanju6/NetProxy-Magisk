package com.fanjv.netproxy.feature.activity.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles
import com.fanjv.netproxy.core.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.glass.GlassTabRow
import top.yukonga.miuix.kmp.glass.GlassTabRowDefaults

@Composable
internal fun ActivityTabs(tabs: List<String>, index: Int, modifier: Modifier, select: (Int) -> Unit) {
    GlassTabRow(
        tabs = tabs, selectedIndex = index, onSelect = select, backdrop = null,
        colors = GlassTabRowDefaults.primaryColors().copy(selectedContentColor = colorScheme.onPrimary),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun ActivityNotice(text: String? = null) {
    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        if (text == null) CircularProgressIndicator(size = 24.dp, strokeWidth = 2.dp)
        else Text(text, color = colorScheme.onSurfaceVariantSummary, style = textStyles.body2)
    }
}

@Composable
internal fun ConfirmActivity(title: String, summary: String, cancel: () -> Unit, confirm: () -> Unit) {
    AppDialog(true, title, summary, onDismissRequest = cancel) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppDialogButton(stringResource(Res.string.common_cancel), cancel, Modifier.weight(1f))
            AppDialogButton(stringResource(Res.string.common_confirm), confirm, Modifier.weight(1f),
                role = DialogActionRole.Destructive)
        }
    }
}

@Composable
internal fun ActivityActions(content: @Composable (snackbar: @Composable () -> Unit, run: (suspend () -> Unit) -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = rememberAppSnackbarHostState()
    var busy by remember { mutableStateOf(false) }
    content({ AppSnackbarHost(snackbar) }) { action ->
        if (!busy) scope.launch {
            busy = true
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                launch { snackbar.showSnackbar(error.userMessage(), withDismissAction = true) }
            } finally {
                busy = false
            }
        }
    }
}

internal fun transfer(up: Long, down: Long, rate: Boolean = false): String {
    val unit = if (rate) "/s" else ""
    return "↑ ${formatBytes(up)}$unit · ↓ ${formatBytes(down)}$unit"
}
