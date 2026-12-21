package com.fanjv.netproxy.core.ui

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource

/** 延迟到界面层解析的用户可见文案，避免 ViewModel 固定写入本地化文本。 */
sealed interface UiText {
    data object Empty : UiText

    data class Plain(val value: String) : UiText

    data class SharedResource(val id: StringResource, val args: List<Any> = emptyList()) : UiText
}

class UiTextException(val text: UiText) : IllegalArgumentException()

fun String.toUiText(): UiText = UiText.Plain(this)

fun Throwable.toUiText(): UiText = when (this) {
    is UiTextException -> text
    else -> userMessage().toUiText()
}

@Composable
fun UiText.resolve(): String = when (this) {
    UiText.Empty -> ""
    is UiText.Plain -> value
    is UiText.SharedResource -> stringResource(id, *args.toTypedArray())
}
