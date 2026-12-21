@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.SetComposingTextCommand
import com.fanjv.netproxy.core.editor.EditorEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkikoInputTest {
    @Test fun compositionReplacesPreeditInsteadOfAppendingIt() {
        val engine = EditorEngine()
        val input = SkikoInputRequest(engine)
        input.onEditCommand(listOf(SetComposingTextCommand("d", 1), SetComposingTextCommand("dai", 1)))
        assertEquals("dai", input.value().text)
        input.onEditCommand(listOf(CommitTextCommand("代", 1)))
        assertNull(engine.composing)
        input.editText { setComposingText("li", 1); commitText("理", 1) }
        assertEquals("代理", input.value().text)
        assertNull(engine.composing)
    }
}
