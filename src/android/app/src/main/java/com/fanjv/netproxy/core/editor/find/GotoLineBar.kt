// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.find

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.editor.GotoLineSession

private object DigitsOnlyInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        for (i in length - 1 downTo 0) {
            if (!charAt(i).isDigit()) delete(i, i + 1)
        }
    }
}

@Composable
internal fun GotoLineBar(session: GotoLineSession, lineCount: Int, onRequestEditorFocus: () -> Unit) {
    if (!session.visible) return
    val fieldFocus = remember { FocusRequester() }
    fun close() {
        session.close()
        onRequestEditorFocus()
    }
    fun jump() {
        if (session.jump()) onRequestEditorFocus()
    }
    BackHandler { close() }
    EditorDock {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FindField(
                session.inputState, stringResource(R.string.json_goto_line_short),
                Modifier.weight(1f).focusRequester(fieldFocus),
                keyboardType = KeyboardType.Number,
                inputTransformation = DigitsOnlyInputTransformation,
                onClose = ::close, onSubmit = { jump() },
            )
            Text(
                stringResource(R.string.json_line_range, lineCount),
                modifier = Modifier.padding(start = 10.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
            ActionChip(stringResource(R.string.json_jump)) { jump() }
            CloseButton(::close)
        }
    }
    LaunchedEffect(Unit) { fieldFocus.requestFocus() }
}
