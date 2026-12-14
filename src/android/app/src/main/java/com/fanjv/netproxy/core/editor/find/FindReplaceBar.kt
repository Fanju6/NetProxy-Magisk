// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.find

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

// 停靠在主窗口内，避免可聚焦的弹窗拦截正文触摸或重建输入法会话。
@Composable
internal fun FindReplaceBar(
    session: FindSession,
    compact: Boolean,
    readOnly: Boolean,
    onRequestEditorFocus: () -> Unit,
) {
    if (!session.visible) return
    val queryFocus = remember { FocusRequester() }
    fun close() {
        session.close()
        onRequestEditorFocus()
    }
    BackHandler { close() }
    val fieldRow = if (compact) Modifier.width(278.dp) else Modifier.fillMaxWidth()
    EditorDock {
        val scroll = rememberScrollState()
        FlowRow(
            modifier = if (compact) Modifier.horizontalScroll(scroll) else Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(fieldRow, verticalAlignment = Alignment.CenterVertically) {
                FindField(
                    session.queryState, stringResource(R.string.json_find),
                    Modifier.weight(1f).focusRequester(queryFocus),
                    onClose = ::close,
                    onSubmit = { if (it) session.prev() else session.next() },
                )
                IconButton(onClick = session::prev, modifier = buttonModifier) {
                    Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.json_prev))
                }
                IconButton(onClick = session::next, modifier = buttonModifier) {
                    Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.json_next))
                }
                CloseButton(::close)
            }
            if (session.replaceVisible && !readOnly) {
                Row(fieldRow, verticalAlignment = Alignment.CenterVertically) {
                    FindField(
                        session.replacementState, stringResource(R.string.json_replace_short),
                        Modifier.weight(1f), onClose = ::close, onSubmit = { session.replaceCurrent() },
                    )
                    ActionChip(stringResource(R.string.json_replace_short)) { session.replaceCurrent() }
                    ActionChip(stringResource(R.string.json_replace_all)) { session.replaceAll() }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = fieldRow) {
                Text(
                    counterText(session), modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MiuixTheme.textStyles.footnote2, maxLines = 1,
                    color = if (session.result.invalidPattern) MiuixTheme.colorScheme.error
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                ActionChip("Aa", session.caseSensitive, stringResource(R.string.json_case)) {
                    session.caseSensitive = !session.caseSensitive
                }
                ActionChip(stringResource(R.string.json_word), session.wholeWord) {
                    session.wholeWord = !session.wholeWord
                }
                ActionChip(".*", session.useRegex, stringResource(R.string.json_regex)) {
                    session.useRegex = !session.useRegex
                }
            }
        }
    }
    LaunchedEffect(Unit) { queryFocus.requestFocus() }
}

@Composable
private fun counterText(session: FindSession): String = when {
    session.query.isEmpty() -> ""
    session.result.invalidPattern -> stringResource(R.string.json_invalid_regex)
    session.result.matches.isEmpty() -> stringResource(R.string.search_no_results)
    else -> {
        val plus = if (session.result.limitHit) "+" else ""
        "${session.activeIndex + 1}/${session.result.matches.size}$plus"
    }
}

@Composable
internal fun EditorDock(content: @Composable () -> Unit) {
    GlassFloatingToolbar(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        outSidePadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    ) {
        androidx.compose.foundation.layout.Box(Modifier.padding(6.dp)) { content() }
    }
}

@Composable
internal fun FindField(
    state: TextFieldState,
    label: String,
    modifier: Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    inputTransformation: InputTransformation? = null,
    onClose: () -> Unit,
    onSubmit: (backward: Boolean) -> Unit,
) {
    GlassTextField(
        state = state,
        label = label,
        useLabelAsPlaceholder = true,
        textStyle = MiuixTheme.textStyles.body2,
        insideMargin = DpSize(12.dp, 8.dp),
        cornerRadius = 16.dp,
        lineLimits = TextFieldLineLimits.SingleLine,
        inputTransformation = inputTransformation,
        keyboardOptions = KeyboardOptions(
            imeAction = if (keyboardType == KeyboardType.Number) ImeAction.Go else ImeAction.Search,
            keyboardType = keyboardType,
        ),
        onKeyboardAction = { onSubmit(false) },
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.Enter, Key.NumPadEnter -> onSubmit(event.isShiftPressed)
                Key.Escape -> onClose()
                else -> return@onPreviewKeyEvent false
            }
            true
        },
    )
}

private val buttonModifier = Modifier.size(40.dp).focusProperties { canFocus = false }

@Composable
internal fun CloseButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = buttonModifier) {
        Icon(MiuixIcons.Symbol.Close1.toImageVector(), stringResource(android.R.string.cancel))
    }
}

@Composable
internal fun ActionChip(label: String, active: Boolean? = null, description: String = label, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    IconButton(
        onClick = onClick,
        modifier = Modifier.focusProperties { canFocus = false }
            .semantics {
                contentDescription = description
                if (active != null) selected = active
            }
            .then(if (active == true) Modifier.background(colors.primary.copy(alpha = 0.14f), CircleShape) else Modifier),
    ) {
        Text(
            label, modifier = Modifier.padding(horizontal = 8.dp), maxLines = 1,
            style = MiuixTheme.textStyles.footnote2,
            color = if (active == false) colors.onSurfaceVariantSummary else colors.primary,
        )
    }
}
